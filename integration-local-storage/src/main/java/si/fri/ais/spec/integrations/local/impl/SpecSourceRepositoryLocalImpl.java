package si.fri.ais.spec.integrations.local.impl;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static si.fri.ais.common.integration.local.filesystem.FileUtil.deleteTree;

import com.arcadedb.database.Database;
import com.arcadedb.database.Document;
import com.arcadedb.database.MutableDocument;
import com.arcadedb.schema.Schema;
import com.arcadedb.schema.Type;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.jbosslog.JBossLog;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import si.fri.ais.common.core.config.StorageConfig;
import si.fri.ais.common.integration.local.arcadedb.ArcadeDbChangelogRepository;
import si.fri.ais.common.integration.local.arcadedb.models.ArcadeDbChangelog;
import si.fri.ais.common.integration.local.arcadedb.models.ArcadeDbVersion;
import si.fri.ais.common.integration.local.arcadedb.scripts.CommonArcadeDbScripts;
import si.fri.ais.spec.core.exceptions.SpecSourceBusyException;
import si.fri.ais.spec.core.exceptions.SpecSourceException;
import si.fri.ais.spec.core.exceptions.SpecSourceNameConflictException;
import si.fri.ais.spec.core.models.SpecSource;
import si.fri.ais.spec.core.ports.incoming.SpecSourceRepository;

@JBossLog
@ApplicationScoped
public class SpecSourceRepositoryLocalImpl implements SpecSourceRepository {
  private static final String TYPE = "SpecSource";
  private static final String ID = "id";
  private static final String WORKSPACE_ID = "workspaceId";
  private static final String NAME = "name";
  private static final String PROVIDER_TYPE = "type";
  private static final String ROOT = "root";
  private static final String PARTITION = "partition";
  private static final String SELECTION_RULES = "selectionRules";
  private static final String STATUS = "status";
  private static final String LAST_SYNC_CURSOR = "lastSyncCursor";
  private static final String SPECS_DIRECTORY = "specs";

  private final ArcadeDbChangelogRepository changelogRepository;
  private final Database database;
  private final StorageConfig storageConfig;
  private final ReentrantLock writeLock = new ReentrantLock();
  private final SpecLockRegistry<ReentrantLock> sourceClaims =
      new SpecLockRegistry<>(ReentrantLock::new);

  public SpecSourceRepositoryLocalImpl(
      ArcadeDbChangelogRepository changelogRepository,
      Database database,
      StorageConfig storageConfig) {
    this.changelogRepository = changelogRepository;
    this.database = database;
    this.storageConfig = storageConfig;
  }

  @PostConstruct
  void init() {
    changelogRepository.runChangelogs(
        List.of(
            new ArcadeDbChangelog(
                "SpecSources",
                new ArcadeDbVersion(1, 0, 0, null),
                "create-spec-source-schema",
                "Creates the SpecSource document type and registration indexes",
                db -> {
                  var type = db.getSchema().getOrCreateDocumentType(TYPE);
                  for (String field :
                      List.of(ID, WORKSPACE_ID, NAME, PROVIDER_TYPE, ROOT, STATUS)) {
                    type.getOrCreateProperty(field, Type.STRING)
                        .setMandatory(true)
                        .setNotNull(true);
                  }
                  type.getOrCreateProperty(PARTITION, Type.STRING);
                  type.getOrCreateProperty(LAST_SYNC_CURSOR, Type.STRING);
                  type.getOrCreateProperty(SELECTION_RULES, Type.LIST)
                      .setMandatory(true)
                      .setNotNull(true);
                  type.getOrCreateTypeIndex(Schema.INDEX_TYPE.LSM_TREE, true, ID);
                  type.getOrCreateTypeIndex(Schema.INDEX_TYPE.LSM_TREE, true, WORKSPACE_ID, NAME);
                  type.getOrCreateTypeIndex(Schema.INDEX_TYPE.LSM_TREE, false, WORKSPACE_ID);
                },
                false)));
  }

  @Override
  public void create(SpecSource source) {
    writeLock.lock();
    try {
      Path directory = sourceDirectory(source.getWorkspaceId(), source.getId());
      boolean parentCreated = false;
      boolean directoryCreated = false;
      try {
        try {
          Files.createDirectory(directory.getParent());
          parentCreated = true;
        } catch (FileAlreadyExistsException existing) {
          if (!Files.isDirectory(directory.getParent(), NOFOLLOW_LINKS)) {
            throw existing;
          }
        }
        Files.createDirectory(directory);
        directoryCreated = true;
        initializeGit(directory);
        database.transaction(() -> insert(source));
      } catch (IOException | GitAPIException | RuntimeException failure) {
        try {
          if (directoryCreated) {
            deleteTree(directory);
          }
          if (parentCreated) {
            removeEmptySpecsDirectory(directory.getParent());
          }
        } catch (IOException cleanupFailure) {
          failure.addSuppressed(cleanupFailure);
        }
        throw failure;
      }
    } catch (IOException failure) {
      throw new UncheckedIOException("Could not create source directory", failure);
    } catch (GitAPIException failure) {
      throw new IllegalStateException("Could not initialize source Git repository", failure);
    } finally {
      writeLock.unlock();
    }
  }

  private void insert(SpecSource source) {
    String workspaceId = source.getWorkspaceId().toString();
    try (var results =
        database.query(
            "sql",
            "SELECT FROM SpecSource WHERE workspaceId = ? AND name = ?",
            workspaceId,
            source.getName())) {
      if (results.hasNext()) {
        throw new SpecSourceNameConflictException(source.getName());
      }
    }

    MutableDocument document =
        database
            .newDocument(TYPE)
            .set(ID, source.getId().toString())
            .set(WORKSPACE_ID, workspaceId)
            .set(NAME, source.getName())
            .set(PROVIDER_TYPE, source.getType());
    saveMutableFields(source, document);
  }

  @Override
  public Optional<SpecSource> source(UUID sourceId) {
    return CommonArcadeDbScripts.searchById(database, TYPE, sourceId).map(this::fromDocument);
  }

  @Override
  public List<SpecSource> sources(UUID workspaceId) {
    try (var results =
        database.query(
            "sql", "SELECT FROM SpecSource WHERE workspaceId = ?", workspaceId.toString())) {
      return results.stream()
          .map(result -> fromDocument(result.getElement().orElseThrow()))
          .toList();
    }
  }

  private SpecLockRegistry.Scope acquireSourceClaim(UUID sourceId) {
    return sourceClaims
        .tryAcquire(sourceId, lock -> lock)
        .orElseThrow(() -> new SpecSourceBusyException("Source is busy: " + sourceId));
  }

  @Override
  public void update(SpecSource source) {
    try (SpecLockRegistry.Scope claim = acquireSourceClaim(source.getId())) {
      database.transaction(() -> {
        Document document = requireDocument(source.getId());
        if (SpecSource.Status.MARKED_FOR_DELETION.name().equals(document.getString(STATUS))) {
          throw new SpecSourceBusyException("Source is marked for deletion: " + source.getId());
        }
        saveMutableFields(source, document.modify());
      });
    }
  }

  @Override
  public void delete(UUID sourceId) {
    try (SpecLockRegistry.Scope claim = acquireSourceClaim(sourceId)) {
      deleteRegistration(sourceId);
    }
  }

  private void deleteRegistration(UUID sourceId) {
    writeLock.lock();
    try {
      Document document = requireDocument(sourceId);
      if (SpecSource.Status.SYNCING.name().equals(document.getString(STATUS))) {
        throw new SpecSourceBusyException("Source is syncing: " + sourceId);
      }
      Path directory = sourceDirectory(UUID.fromString(document.getString(WORKSPACE_ID)), sourceId);
      database.transaction(() ->
          requireDocument(sourceId)
              .modify()
              .set(STATUS, SpecSource.Status.MARKED_FOR_DELETION.name())
              .save());

      if (!Files.notExists(directory, NOFOLLOW_LINKS)) {
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) {
          throw new IOException("Source path is not a directory: " + directory);
        }
        deleteTree(directory);
      }
      removeEmptySpecsDirectory(directory.getParent());
      database.transaction(() -> database.deleteRecord(requireDocument(sourceId)));
    } catch (IOException failure) {
      throw new UncheckedIOException("Could not delete source directory", failure);
    } finally {
      writeLock.unlock();
    }
  }

  private Path sourceDirectory(UUID workspaceId, UUID sourceId) throws IOException {
    Path workspace = storageConfig.dataPath().toRealPath().resolve(workspaceId.toString());
    if (!Files.isDirectory(workspace, NOFOLLOW_LINKS)) {
      throw new SpecSourceException(
          SpecSourceException.Code.WORKSPACE_UNAVAILABLE,
          "Workspace directory unavailable: " + workspaceId);
    }
    Path specs = workspace.resolve(SPECS_DIRECTORY);
    if (!Files.notExists(specs, NOFOLLOW_LINKS) && !Files.isDirectory(specs, NOFOLLOW_LINKS)) {
      throw new IOException("Specs path is not a directory: " + specs);
    }
    return specs.resolve(sourceId.toString());
  }

  private void removeEmptySpecsDirectory(Path directory) throws IOException {
    try {
      Files.deleteIfExists(directory);
    } catch (DirectoryNotEmptyException ignored) {
      // Other source directories still use this parent.
    }
  }

  private Document requireDocument(UUID sourceId) {
    return CommonArcadeDbScripts.searchById(database, TYPE, sourceId)
        .orElseThrow(() ->
            new SpecSourceException(
                SpecSourceException.Code.SOURCE_UNAVAILABLE, "Source unavailable: " + sourceId));
  }

  private void initializeGit(Path directory) throws GitAPIException {
    try (Git git =
        Git.init()
            .setDirectory(directory.toFile())
            .setGitDir(directory.resolve(".git").toFile())
            .call()) {
      log.debugf("Git repository was initialized %s", git.toString());
      // Closing Git releases the repository handle before the database write.
    }
  }

  private void saveMutableFields(SpecSource source, MutableDocument document) {
    document
        .set(ROOT, source.getRoot())
        .set(PARTITION, source.getPartition())
        .set(SELECTION_RULES, List.copyOf(source.getSelectionRules()))
        .set(STATUS, source.getStatus().name())
        .set(LAST_SYNC_CURSOR, source.getLastSyncCursor())
        .save();
  }

  private SpecSource fromDocument(Document document) {
    return SpecSource.builder()
        .id(UUID.fromString(document.getString(ID)))
        .workspaceId(UUID.fromString(document.getString(WORKSPACE_ID)))
        .name(document.getString(NAME))
        .type(document.getString(PROVIDER_TYPE))
        .root(document.getString(ROOT))
        .partition(document.getString(PARTITION))
        .selectionRules(List.copyOf(document.getList(SELECTION_RULES)))
        .status(SpecSource.Status.valueOf(document.getString(STATUS)))
        .lastSyncCursor(document.getString(LAST_SYNC_CURSOR))
        .build();
  }
}
