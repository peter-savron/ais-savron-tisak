package si.fri.ais.spec.integrations.local.impl;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.arcadedb.database.Database;
import com.arcadedb.database.Document;
import com.arcadedb.database.MutableDocument;
import com.arcadedb.graph.Edge;
import com.arcadedb.graph.MutableVertex;
import com.arcadedb.graph.Vertex;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.locks.LockSupport;
import java.util.concurrent.locks.ReentrantLock;
import lombok.extern.jbosslog.JBossLog;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.Status;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheEditor;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.errors.LockFailedException;
import org.eclipse.jgit.lib.CommitBuilder;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;
import si.fri.ais.common.core.config.StorageConfig;
import si.fri.ais.common.core.utils.files.MimeTypeFileExtensions;
import si.fri.ais.common.integration.local.arcadedb.ArcadeDbChangelogRepository;
import si.fri.ais.common.integration.local.filesystem.FileUtil;
import si.fri.ais.spec.core.exceptions.SpecSourceBusyException;
import si.fri.ais.spec.core.exceptions.SpecSourceException;
import si.fri.ais.spec.core.models.RawSpecRevision;
import si.fri.ais.spec.core.models.Spec;
import si.fri.ais.spec.core.models.SpecContentDiff;
import si.fri.ais.spec.core.models.SpecDiff;
import si.fri.ais.spec.core.models.SpecIdentifiers;
import si.fri.ais.spec.core.models.SpecProcessingStage;
import si.fri.ais.spec.core.models.SpecSource;
import si.fri.ais.spec.core.ports.outgoing.SpecRepository;
import si.fri.ais.spec.core.services.SpecDiffMapper;
import si.fri.ais.spec.core.services.SpecProcessingStageMapper;
import si.fri.ais.spec.integrations.local.mappers.SpecVertexMapper;
import si.fri.ais.spec.integrations.local.values.SpecArcadeDbValues;

/** Stores Spec metadata in ArcadeDB and committed publications in the source Git repository. */
@JBossLog
@ApplicationScoped
public class SpecRepositoryLocalImpl implements SpecRepository {
  private static final String SPECS_DIRECTORY = "specs";
  private static final int INDEX_LOCK_ATTEMPTS = 100;
  private static final long INDEX_LOCK_RETRY_NANOS = 10_000_000L;

  private static final String SNAPSHOT_MESSAGE = "Publish Spec snapshot";
  private static final String DEFAULT_EXTENSION = ".txt";
  private static final PersonIdent SNAPSHOT_AUTHOR = new PersonIdent("Bistra", "bistra@localhost");

  private final Database database;
  private final SpecQueries queries;
  private final SpecVertexMapper vertexMapper;
  private final SpecDiffMapper diffMapper;
  private final SpecProcessingStageMapper stageMapper;
  private final SpecLockRegistry<ReentrantLock> stageLocks =
      new SpecLockRegistry<>(ReentrantLock::new);
  private final ArcadeDbChangelogRepository changelogRepository;
  private final StorageConfig storageConfig;

  /** Supplies schema registration and access to the local data root. */
  public SpecRepositoryLocalImpl(
      Database database,
      SpecQueries queries,
      ArcadeDbChangelogRepository changelogRepository,
      StorageConfig storageConfig,
      SpecVertexMapper vertexMapper,
      SpecDiffMapper diffMapper,
      SpecProcessingStageMapper stageMapper) {
    this.database = database;
    this.queries = queries;
    this.vertexMapper = vertexMapper;
    this.diffMapper = diffMapper;
    this.stageMapper = stageMapper;
    this.changelogRepository = changelogRepository;
    this.storageConfig = storageConfig;
  }

  /** Applies the changelogs for Specs, stages and reverse metadata history. */
  @PostConstruct
  void init() {
    changelogRepository.runChangelogs(SpecArcadeDbValues.SPEC_CHANGELOGS);
  }

  /** {@inheritDoc} */
  @Override
  public Optional<Spec> get(UUID rawId) {
    return queries.get(rawId);
  }

  /** {@inheritDoc} */
  @Override
  public Optional<SpecProcessingStage> getStage(UUID rawId) {
    return queries.getStage(rawId);
  }

  /** {@inheritDoc} */
  @Override
  public List<SpecProcessingStage> getStaged(UUID sourceId) {
    return queries.getStaged(sourceId);
  }

  /** {@inheritDoc} */
  @Override
  public List<Spec> items(UUID sourceId) {
    return queries.items(sourceId);
  }

  /** {@inheritDoc} */
  @Override
  public List<Spec> queryUnprocessable(UUID sourceId) {
    return queries.queryUnprocessable(sourceId);
  }

  /** {@inheritDoc} */
  @Override
  public List<Spec> publications(UUID sourceId, boolean includeDeleted) {
    return queries.publications(sourceId, includeDeleted);
  }

  /** {@inheritDoc} */
  @Override
  public Optional<Spec> published(UUID rawId) {
    return queries.published(rawId);
  }

  /** {@inheritDoc} */
  @Override
  public List<SpecIdentifiers> identifiers(UUID sourceId) {
    return queries.identifiers(sourceId);
  }

  /** {@inheritDoc} */
  @Override
  public Optional<InputStream> content(UUID rawId, boolean includeIgnored) {
    return get(rawId)
        .filter(spec ->
            spec.getProcessed() != null
                && !spec.isDeleted()
                && (includeIgnored || !spec.isIgnored()))
        .flatMap(spec -> {
          Spec.Processed processed = spec.getProcessed();
          try (Git git =
              openSourceGit(queries.workspaceId(spec.getSourceId()), spec.getSourceId())) {
            Optional<ObjectLoader> blob =
                findBlob(git, ObjectId.fromString(spec.getRevision()), processed.getFileName());
            return blob.isEmpty()
                ? Optional.empty()
                : Optional.of(new ByteArrayInputStream(blob.orElseThrow().getBytes()));
          } catch (IOException failure) {
            throw new UncheckedIOException("Could not read Spec publication " + rawId, failure);
          }
        });
  }

  /** {@inheritDoc} */
  @Override
  public void stage(SpecProcessingStage stage, InputStream content) {
    storeStage(stage, content);
  }

  /** {@inheritDoc} */
  @Override
  public void stage(SpecProcessingStage stage) {
    storeStage(stage, null);
  }

  // TODO: Reconcile the Git index and working file when a metadata-only stage supersedes staged
  // content.
  /** Stores the candidate and its optional replacement publication. */
  private void storeStage(SpecProcessingStage stage, InputStream content) {
    try (SpecLockRegistry.Scope specLock = stageLocks.acquire(stage.getId(), lock -> lock)) {
      queries.requireSyncing(stage.getSourceId());
      boolean deleting = stage.isDeleted();
      if (!deleting && content == null) {
        saveStage(stage);
        return;
      }
      try (Git git = openSourceGit(queries.workspaceId(stage.getSourceId()), stage.getSourceId())) {
        if (deleting) {
          saveIndexedStage(git, stage, null);
        } else {
          writeAndStageFile(git, stage, content, managedFile(git, managedName(stage)));
        }
      }
    } catch (IOException failure) {
      throw new UncheckedIOException("Could not stage Spec " + stage.getId(), failure);
    }
  }

  /** Saves only stage metadata under the source claim. */
  private void saveStage(SpecProcessingStage stage) {
    database.transaction(
        () -> {
          queries.requireSyncing(stage.getSourceId());
          MutableDocument document =
              queries
                  .find(SpecArcadeDbValues.STAGE_TYPE, stage.getId())
                  .map(Document::modify)
                  .orElseGet(() -> database.newDocument(SpecArcadeDbValues.STAGE_TYPE));
          if (document.getIdentity() != null
              && !stage
                  .getSourceId()
                  .toString()
                  .equals(document.getString(SpecArcadeDbValues.SOURCE_ID))) {
            throw new IllegalArgumentException(
                "Spec stage belongs to another source: " + stage.getId());
          }
          vertexMapper.updateStageDocument(stage, document);
          document.save();
        },
        false);
  }

  /** Writes the Spec directly and restores its previous Git content if staging fails. */
  private void writeAndStageFile(
      Git git, SpecProcessingStage stage, InputStream content, Path destination)
      throws IOException {
    String fileName = destination.getFileName().toString();
    ObjectId rollbackBlob = captureRollbackBlob(git, destination);

    try {
      writeSpecFile(destination, content);
      ObjectId blob = storeFileAsGitBlob(git, destination);
      saveIndexedStage(git, stage, indexEntry(fileName, blob));
    } catch (IOException | RuntimeException failure) {
      try {
        if (rollbackBlob == null) {
          Files.deleteIfExists(destination);
        } else {
          writeGitFile(git, rollbackBlob, destination);
        }
      } catch (IOException restoreFailure) {
        failure.addSuppressed(restoreFailure);
      }
      throw failure;
    }
  }

  /** Returns the blob to restore if this write fails, or null if the file is new. */
  private ObjectId captureRollbackBlob(Git git, Path destination) throws IOException {
    if (Files.notExists(destination, NOFOLLOW_LINKS)) {
      return null;
    }
    if (!Files.isRegularFile(destination, NOFOLLOW_LINKS)) {
      throw new IOException("Invalid Spec file: " + destination);
    }
    DirCacheEntry indexed =
        git.getRepository().readDirCache().getEntry(destination.getFileName().toString());
    if (indexed != null) {
      return indexed.getObjectId();
    }
    // Preserve an existing unindexed file for rollback without staging it.
    return storeFileAsGitBlob(git, destination);
  }

  /** Replaces the file contents without closing the caller's input stream. */
  private void writeSpecFile(Path destination, InputStream content) throws IOException {
    try (OutputStream output =
        Files.newOutputStream(
            destination,
            StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.WRITE,
            NOFOLLOW_LINKS)) {
      content.transferTo(output);
    }
  }

  /** Writes a stored Git blob directly to the managed file. */
  private void writeGitFile(Git git, ObjectId blob, Path destination) throws IOException {
    try (InputStream content = git.getRepository().open(blob, Constants.OBJ_BLOB).openStream()) {
      writeSpecFile(destination, content);
    }
  }

  /** Stores the file bytes as a Git blob. The caller decides whether to stage it. */
  private ObjectId storeFileAsGitBlob(Git git, Path file) throws IOException {
    try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ, NOFOLLOW_LINKS);
        ObjectInserter inserter = git.getRepository().newObjectInserter()) {
      ObjectId blob =
          inserter.insert(Constants.OBJ_BLOB, channel.size(), Channels.newInputStream(channel));
      inserter.flush();
      return blob;
    }
  }

  /** Stages one path and removes the prior working file only if the path changed. */
  private void saveIndexedStage(Git git, SpecProcessingStage stage, DirCacheEntry replacement)
      throws IOException {
    DirCacheEntry previous = replaceIndexEntry(git, stage.getId(), replacement);
    Path removed = null;
    try {
      if (previous != null
          && (replacement == null
              || !previous.getPathString().equals(replacement.getPathString()))) {
        Path oldFile = managedFile(git, previous.getPathString());
        if (Files.deleteIfExists(oldFile)) {
          removed = oldFile;
        }
      }
      saveStage(stage);
    } catch (IOException | RuntimeException failure) {
      try {
        replaceIndexEntry(git, stage.getId(), previous);
      } catch (IOException rollbackFailure) {
        failure.addSuppressed(rollbackFailure);
      }
      if (removed != null) {
        try {
          writeGitFile(git, previous.getObjectId(), removed);
        } catch (IOException rollbackFailure) {
          failure.addSuppressed(rollbackFailure);
        }
      }
      throw failure;
    }
  }

  /** Replaces the Spec's single index entry under Git's native index lock. */
  private DirCacheEntry replaceIndexEntry(Git git, UUID id, DirCacheEntry replacement)
      throws IOException {
    DirCache index = lockGitIndex(git);
    try {
      String prefix = id + ".";
      int match = index.findEntry(prefix);
      int offset = match < 0 ? -match - 1 : match;
      DirCacheEntry candidate = offset < index.getEntryCount() ? index.getEntry(offset) : null;
      DirCacheEntry previous =
          candidate != null && candidate.getPathString().startsWith(prefix)
              ? new DirCacheEntry(candidate)
              : null;
      DirCacheEditor editor = index.editor();
      if (previous != null
          && (replacement == null
              || !previous.getPathString().equals(replacement.getPathString()))) {
        editor.add(new DirCacheEditor.DeletePath(previous.getPathString()));
      }
      if (replacement != null) {
        editor.add(
            new DirCacheEditor.PathEdit(replacement) {
              @Override
              public void apply(DirCacheEntry entry) {
                entry.copyMetaData(replacement);
              }
            });
      }
      if (!editor.commit()) {
        throw new IOException("Could not update the Git index for Spec " + id);
      }
      return previous;
    } finally {
      index.unlock();
    }
  }

  /** Waits briefly for concurrent Git index edits without holding a source-level lock. */
  private DirCache lockGitIndex(Git git) throws IOException {
    for (int attempt = 1; ; attempt++) {
      try {
        return git.getRepository().lockDirCache();
      } catch (LockFailedException failure) {
        if (attempt == INDEX_LOCK_ATTEMPTS || Thread.currentThread().isInterrupted()) {
          throw failure;
        }
        LockSupport.parkNanos(INDEX_LOCK_RETRY_NANOS);
      }
    }
  }

  /** Makes a Git index entry pointing at the staged blob. */
  private DirCacheEntry indexEntry(String fileName, ObjectId blob) {
    DirCacheEntry entry = new DirCacheEntry(fileName);
    entry.setFileMode(FileMode.REGULAR_FILE);
    entry.setObjectId(blob);
    return entry;
  }

  // TODO: Coordinate stage selection with concurrent staging so every candidate is validated before
  // publication.
  // TODO: Distinguish a fresh empty sync, which needs a commit, from a retry of an already
  // published sync.
  /** {@inheritDoc} */
  @Override
  public void commitSync(UUID sourceId) {
    try {
      List<Document> stageRecords = queries.records(SpecArcadeDbValues.STAGE_TYPE, sourceId);
      List<SpecProcessingStage> stages =
          stageRecords.stream()
              .map(vertexMapper::readStage)
              .sorted(Comparator.comparing(SpecProcessingStage::getId))
              .toList();
      List<SpecLockRegistry.Scope> specLocks = new ArrayList<>(stages.size());
      try (Git git = openSourceGit(queries.workspaceId(sourceId), sourceId)) {
        for (SpecProcessingStage stage : stages) {
          specLocks.add(stageLocks.acquire(stage.getId(), lock -> lock));
        }
        database.transaction(
            () -> {
              queries.requireSyncing(sourceId);
              if (!stages.isEmpty()) {
                try {
                  publish(git, sourceId, stages);
                  stageRecords.forEach(database::deleteRecord);
                } catch (IOException failure) {
                  throw new UncheckedIOException(failure);
                }
              }
            },
            false,
            1);
        if (!stages.isEmpty()) {
          warnIfGitDirty(git, sourceId);
        }
      } finally {
        specLocks.reversed().forEach(SpecLockRegistry.Scope::close);
      }
    } catch (IOException | RuntimeException failure) {
      throw new SpecSourceException(
          SpecSourceException.Code.SNAPSHOT_COMMIT_FAILED,
          "Could not commit snapshot for " + sourceId,
          failure);
    }
  }

  /** Reports changes left after a snapshot without modifying the working tree or index. */
  private void warnIfGitDirty(Git git, UUID sourceId) {
    try {
      Status status = git.status().call();
      if (!status.isClean()) {
        Set<String> paths = new TreeSet<>(status.getUncommittedChanges());
        paths.addAll(status.getUntracked());
        log.warnf("Git changes remain after committing Spec source %s: %s", sourceId, paths);
      }
    } catch (GitAPIException | RuntimeException failure) {
      log.warnf(failure, "Could not check Git status after committing Spec source %s", sourceId);
    }
  }

  // TODO: Keep the published head unchanged if promotion fails and reuse the prepared commit on
  // retry.
  /** Commits Git first, then promotes every stage in the database transaction. */
  private void publish(Git git, UUID sourceId, List<SpecProcessingStage> stages)
      throws IOException {
    // Git commit of the chagned files
    ObjectId revision = commitPublication(git, sourceId, stages);
    // Sets SpecProcessingStage to Spec
    stages.forEach(stage -> promotePublication(stage, revision));
  }

  private void prepareStage(
      UUID sourceId, SpecProcessingStage stage, DirCache stagedIndex, DirCacheEditor editor) {
    requireCompleteStage(stage);

    ObjectId blobId = findReplacementBlob(stage, stagedIndex);
    preparePublication(stage, findPreviousSpec(sourceId, stage.getId()), blobId, editor);
  }

  private void requireCompleteStage(SpecProcessingStage stage) {
    if (stage.getLastProcessingStatus() != Spec.ProcessingStatus.DONE
        && stage.getLastProcessingStatus() != Spec.ProcessingStatus.UNPROCESSABLE) {
      throw new IllegalStateException("Spec has an incomplete stage: " + stage.getId());
    }
  }

  private Spec findPreviousSpec(UUID sourceId, UUID specId) {
    Spec previous =
        queries
            .find(SpecArcadeDbValues.SPEC_TYPE, specId)
            .map(record -> vertexMapper.readSpec(record.asVertex(), false))
            .orElse(null);
    if (previous != null && !sourceId.equals(previous.getSourceId())) {
      throw new IllegalStateException("Spec belongs to another source: " + specId);
    }
    return previous;
  }

  private ObjectId findReplacementBlob(SpecProcessingStage stage, DirCache stagedIndex) {
    if (!replacesContent(stage)) {
      return null;
    }
    DirCacheEntry entry = stagedIndex.getEntry(managedName(stage));
    if (entry == null) {
      throw new IllegalStateException(
          "Publication content is missing from the Git index for Spec " + stage.getId());
    }
    return entry.getObjectId();
  }

  private boolean replacesContent(SpecProcessingStage stage) {
    return stage.getProcessed() != null
        && stage.getProcessed().getFileName() == null
        && stage.getLastProcessingStatus() == Spec.ProcessingStatus.DONE
        && !stage.isDeleted();
  }

  private ObjectId commitPublication(Git git, UUID sourceId, List<SpecProcessingStage> stages)
      throws IOException {
    ObjectId parent = git.getRepository().resolve(Constants.HEAD);
    DirCache index = readIndex(git, parent);

    DirCacheEditor editor = index.editor();
    DirCache stagedIndex = git.getRepository().readDirCache();
    stages.forEach(stage -> prepareStage(sourceId, stage, stagedIndex, editor));
    editor.finish();

    ObjectId revision;
    try (ObjectInserter inserter = git.getRepository().newObjectInserter()) {
      revision = writeCommit(inserter, index, parent, snapshotIdentity(), SNAPSHOT_MESSAGE);
    }
    advanceHead(git, parent, revision);
    return revision;
  }

  private void promotePublication(SpecProcessingStage stage, ObjectId revision) {
    stage.setRevision(revision.name());
    promote(stage);
  }

  /** Selects the managed filename and applies file additions or removals to the candidate tree. */
  private void preparePublication(
      SpecProcessingStage stage, Spec previous, ObjectId blobId, DirCacheEditor editor) {
    Spec.Processed previousPublication = previous == null ? null : previous.getProcessed();
    String previousName = previousPublication == null ? null : previousPublication.getFileName();
    if (blobId == null) {
      if (stage.isDeleted() && previousName != null) {
        editor.add(new DirCacheEditor.DeletePath(previousName));
      }
      return;
    }

    Spec.Processed processed = stage.getProcessed();
    String fileName = managedName(stage);
    if (previousName != null && !previousName.equals(fileName)) {
      editor.add(new DirCacheEditor.DeletePath(previousName));
    }
    stageBlob(editor, fileName, blobId);
    processed.setFileName(fileName);
    processed.setLocation(fileName);
  }

  /** Adds a normalized blob at the managed path in the candidate index. */
  private void stageBlob(DirCacheEditor editor, String fileName, ObjectId blobId) {
    editor.add(
        new DirCacheEditor.PathEdit(fileName) {
          @Override
          public void apply(DirCacheEntry entry) {
            entry.setFileMode(FileMode.REGULAR_FILE);
            entry.setObjectId(blobId);
          }
        });
  }

  /** Derives the stable filename for both staging and publication. */
  private String managedName(Spec spec) {
    String extension =
        MimeTypeFileExtensions.extensionFor(spec.getProcessed().getFormat())
            .orElse(DEFAULT_EXTENSION);
    return spec.getId() + extension;
  }

  /** Saves the committed vertex and replaces its latest-history edge in the same transaction. */
  private void promote(SpecProcessingStage stage) {
    Optional<Document> stored = queries.find(SpecArcadeDbValues.SPEC_TYPE, stage.getId());
    MutableVertex spec =
        stored
            .map(document -> document.asVertex().modify())
            .orElseGet(() -> database.newVertex(SpecArcadeDbValues.SPEC_TYPE));
    if (stored.isEmpty()) {
      vertexMapper.updateSpecVertex(stage, spec);
      spec.save();
      return;
    }
    Vertex previousVertex = stored.orElseThrow().asVertex();
    Spec previous = vertexMapper.readSpec(previousVertex, false);
    SpecDiff diff = diffMapper.fromStage(previous, stage);
    MutableVertex history = database.newVertex(SpecArcadeDbValues.DIFF_TYPE);
    vertexMapper.updateDiffVertex(diff, history);
    history.set(SpecArcadeDbValues.PREVIOUS_SNAPSHOT, previousVertex.toMap(false));
    history.save();
    if (diff.getLastDiffId() != null) {
      Vertex predecessor =
          queries.find(SpecArcadeDbValues.DIFF_TYPE, diff.getLastDiffId()).orElseThrow().asVertex();
      history.newEdge(SpecArcadeDbValues.PREVIOUS_DIFF_EDGE, predecessor);
    }
    for (Edge edge :
        previousVertex.getEdges(Vertex.DIRECTION.OUT, SpecArcadeDbValues.LATEST_DIFF_EDGE)) {
      database.deleteRecord(edge);
    }
    // Reload after edge changes so the update keeps the latest adjacency metadata.
    spec =
        queries.find(SpecArcadeDbValues.SPEC_TYPE, stage.getId()).orElseThrow().asVertex().modify();
    vertexMapper.updateSpecVertex(stage, spec);
    spec.save();
    spec.newEdge(SpecArcadeDbValues.LATEST_DIFF_EDGE, history);
  }

  /** Advances the source branch before metadata promotion. */
  private void advanceHead(Git git, ObjectId parent, ObjectId revision) throws IOException {
    RefUpdate head = git.getRepository().updateRef(Constants.HEAD);
    head.setExpectedOldObjectId(parent == null ? ObjectId.zeroId() : parent);
    head.setNewObjectId(revision);
    RefUpdate.Result result = head.update();
    if (result != RefUpdate.Result.NEW && result != RefUpdate.Result.FAST_FORWARD) {
      throw new IOException("Could not commit Spec snapshot to Git: " + result);
    }
  }

  /** {@inheritDoc} */
  @Override
  public Optional<List<RawSpecRevision>> getRevisions(UUID rawId) {
    return published(rawId)
        .map(spec -> {
          try (Git git =
                  openSourceGit(queries.workspaceId(spec.getSourceId()), spec.getSourceId());
              RevWalk walk = new RevWalk(git.getRepository())) {
            List<RawSpecRevision> revisions = new ArrayList<>();
            for (Spec historical : queries.history(spec)) {
              if (!queries.isVisiblePublication(historical)) {
                continue;
              }
              String revision = historical.getRevision();
              if (revision != null) {
                revisions.add(
                    RawSpecRevision.builder()
                        .id(historyCursor(historical))
                        .publishedAt(
                            walk.parseCommit(ObjectId.fromString(revision))
                                .getCommitterIdent()
                                .getWhenAsInstant())
                        .build());
              }
            }
            Collections.reverse(revisions);
            return List.copyOf(revisions);
          } catch (IOException failure) {
            throw new UncheckedIOException(
                "Could not read Spec revision history " + rawId, failure);
          }
        });
  }

  /** {@inheritDoc} */
  @Override
  public Optional<SpecDiff> diff(UUID rawId, String base, String target) {
    return published(rawId)
        .flatMap(spec -> {
          List<Spec> history =
              queries.history(spec).stream()
                  .filter(queries::isVisiblePublication)
                  .filter(item -> item.getRevision() != null)
                  .toList();
          Optional<Spec> previous =
              history.stream().filter(item -> base.equals(historyCursor(item))).findFirst();
          Optional<Spec> next =
              history.stream().filter(item -> target.equals(historyCursor(item))).findFirst();
          return previous.flatMap(before ->
              next.map(after -> diffMapper.fromStage(before, stageMapper.fromSpec(after))));
        });
  }

  /**
   * Identifies a snapshot by the history entry it follows, or by the Spec ID for its first version.
   */
  private String historyCursor(Spec snapshot) {
    UUID historyId = snapshot.getLastDiffId() == null ? snapshot.getId() : snapshot.getLastDiffId();
    return historyId + "@" + snapshot.getRevision();
  }

  /** {@inheritDoc} */
  @Override
  public void deleteSourceSpecs(UUID sourceId) {
    try {
      Optional<Document> source = queries.findSource(sourceId);
      if (source.isPresent()) {
        if (SpecSource.Status.SYNCING
            .name()
            .equals(source.orElseThrow().getString(SpecQueries.SOURCE_STATUS))) {
          throw new SpecSourceBusyException("Source is syncing: " + sourceId);
        }
        Path directory = managedSourceDirectory(queries.workspaceId(sourceId), sourceId);
        if (!Files.notExists(directory, NOFOLLOW_LINKS)) {
          FileUtil.deleteTree(directory);
        }
      }
      database.transaction(() -> {
        queries
            .records(SpecArcadeDbValues.SPEC_TYPE, sourceId)
            .forEach(document -> deletePublication(document.asVertex()));
        queries.records(SpecArcadeDbValues.STAGE_TYPE, sourceId).forEach(database::deleteRecord);
      });
    } catch (IOException failure) {
      throw new UncheckedIOException("Could not remove managed files for " + sourceId, failure);
    }
  }

  /** Deletes one publication and its private reverse-history chain. */
  private void deletePublication(Vertex publication) {
    List<Vertex> history = new ArrayList<>();
    Vertex current = publication;
    String edgeType = SpecArcadeDbValues.LATEST_DIFF_EDGE;
    while (current != null) {
      Iterator<Vertex> adjacent = current.getVertices(Vertex.DIRECTION.OUT, edgeType).iterator();
      current = adjacent.hasNext() ? adjacent.next() : null;
      if (current != null) {
        history.add(current);
      }
      edgeType = SpecArcadeDbValues.PREVIOUS_DIFF_EDGE;
    }
    database.deleteRecord(publication);
    history.forEach(database::deleteRecord);
  }

  /** Opens the managed source repository. The caller must close the returned handle. */
  private Git openSourceGit(UUID workspaceId, UUID sourceId) throws IOException {
    Path source = managedSourceDirectory(workspaceId, sourceId);
    if (!Files.isDirectory(source.resolve(Constants.DOT_GIT), NOFOLLOW_LINKS)) {
      throw new IOException("Source Git directory unavailable: " + source);
    }
    return Git.open(source.toFile());
  }

  /** Resolves the source path without traversing symbolic links in managed directories. */
  private Path managedSourceDirectory(UUID workspaceId, UUID sourceId) throws IOException {
    Path workspace = storageConfig.dataPath().toRealPath().resolve(workspaceId.toString());
    Path specs = workspace.resolve(SPECS_DIRECTORY);
    Path source = specs.resolve(sourceId.toString());
    for (Path component : List.of(workspace, specs, source)) {
      if (!Files.notExists(component, NOFOLLOW_LINKS)
          && !Files.isDirectory(component, NOFOLLOW_LINKS)) {
        throw new IOException("Invalid managed directory: " + component);
      }
    }
    return source;
  }

  /** Resolves a single managed filename within the working tree. */
  private Path managedFile(Git git, String fileName) throws IOException {
    Path file = Path.of(fileName);
    if (file.isAbsolute()
        || fileName.isBlank()
        || file.getNameCount() != 1
        || !fileName.equals(file.normalize().toString())
        || "..".equals(fileName)
        || Constants.DOT_GIT.equalsIgnoreCase(fileName)) {
      throw new IOException("Invalid managed filename: " + fileName);
    }
    return git.getRepository().getWorkTree().toPath().resolve(file);
  }

  /** Finds a committed file by its exact tree path. A missing path returns an empty result. */
  private Optional<ObjectLoader> findBlob(Git git, ObjectId commitId, String relativePath)
      throws IOException {
    Optional<ObjectId> blobId = findBlobId(git, commitId, relativePath);
    return blobId.isEmpty()
        ? Optional.empty()
        : Optional.of(git.getRepository().open(blobId.orElseThrow(), Constants.OBJ_BLOB));
  }

  /** Resolves the exact path inside the selected commit tree. */
  private Optional<ObjectId> findBlobId(Git git, ObjectId commitId, String relativePath)
      throws IOException {
    try (RevWalk revisions = new RevWalk(git.getRepository());
        TreeWalk entry =
            TreeWalk.forPath(
                git.getRepository(), relativePath, revisions.parseCommit(commitId).getTree())) {
      return entry == null ? Optional.empty() : Optional.of(entry.getObjectId(0));
    }
  }

  /** Reads one committed blob as line-oriented text for diff computation. */
  private RawText readText(Git git, ObjectId commitId, String relativePath) throws IOException {
    Optional<ObjectLoader> blob = findBlob(git, commitId, relativePath);
    return blob.isEmpty() ? RawText.EMPTY_TEXT : new RawText(blob.orElseThrow().getBytes());
  }

  /** Converts a Git line to a one-based line while preserving its original delimiter. */
  private SpecContentDiff.Line line(RawText text, int index) {
    return SpecContentDiff.Line.builder()
        .number(index + 1)
        .text(text.getString(index, index + 1, false))
        .build();
  }

  /** Loads an in-memory candidate index from the authoritative parent commit. */
  private DirCache readIndex(Git git, ObjectId parent) throws IOException {
    if (parent == null) {
      return DirCache.newInCore();
    }
    try (RevWalk walk = new RevWalk(git.getRepository())) {
      return DirCache.read(walk.getObjectReader(), walk.parseCommit(parent).getTree());
    }
  }

  /** Uses the application identity with the current UTC publication time. */
  private PersonIdent snapshotIdentity() {
    return new PersonIdent(SNAPSHOT_AUTHOR, Instant.now(), ZoneOffset.UTC);
  }

  /** Writes the supplied index and commit objects without changing any refs. */
  private ObjectId writeCommit(
      ObjectInserter inserter,
      DirCache index,
      ObjectId parentId,
      PersonIdent identity,
      String message)
      throws IOException {
    CommitBuilder commit = new CommitBuilder();
    commit.setTreeId(index.writeTree(inserter));
    if (parentId != null) {
      commit.setParentId(parentId);
    }
    commit.setAuthor(identity);
    commit.setCommitter(identity);
    commit.setMessage(message);
    ObjectId revision = inserter.insert(commit);
    inserter.flush();
    return revision;
  }
}
