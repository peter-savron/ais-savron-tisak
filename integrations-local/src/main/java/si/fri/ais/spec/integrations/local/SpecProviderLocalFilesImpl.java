package si.fri.ais.spec.integrations.local;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;
import si.fri.ais.common.core.config.StorageConfig;
import si.fri.ais.common.core.utils.files.ResettableFile;
import si.fri.ais.common.core.utils.files.ResettableTempFile;
import si.fri.ais.spec.core.exceptions.SpecSourceException;
import si.fri.ais.spec.core.exceptions.SpecSourceReadException;
import si.fri.ais.spec.core.exceptions.SpecSourceValidationException;
import si.fri.ais.spec.core.models.SpecProcessingEvent;
import si.fri.ais.spec.core.models.SpecSource;
import si.fri.ais.spec.core.models.SpecSyncEvent;
import si.fri.ais.spec.core.ports.incoming.SpecProvider;

@ApplicationScoped
@Named("LOCAL_FILES")
public class SpecProviderLocalFilesImpl implements SpecProvider {

  private static final String CHANGES_FILENAME = "changes.txt";
  private static final String DISCOVERY_LOCK_FILENAME = "discovery.lock";
  private static final String FIELD_SEPARATOR = "\t";
  private static final Map<UUID, ReentrantLock> DISCOVERY_LOCKS = new ConcurrentHashMap<>();
  private final StorageConfig storageConfig;

  public SpecProviderLocalFilesImpl(StorageConfig storageConfig) {
    this.storageConfig = storageConfig;
  }

  @Override
  public String describeConfiguration() {
    return """
    - **Root** (required). Use a local directory path such as `/work/specs`.
      Relative paths are resolved against the process's working directory.
    - **Subfolder**. Leave unset and include the full directory path in Root.
    - **Selection**. All regular files under Root are scanned recursively.
      Symbolic links are skipped. Selection rules are unavailable.
    """;
  }

  @Override
  public void validate(SpecSource source) {
    List<SpecSourceValidationException.Violation> violations = new ArrayList<>();
    try {
      checkedRoot(source);
    } catch (IOException | IllegalArgumentException | SecurityException failure) {
      violations.add(new SpecSourceValidationException.Violation("root", failure.getMessage()));
    }
    if (source.getPartition() != null) {
      violations.add(
          new SpecSourceValidationException.Violation(
              "partition",
              "Include the subfolder in the root path instead, partitioning is not available."));
    }
    if (source.getSelectionRules() != null && !source.getSelectionRules().isEmpty()) {
      violations.add(
          new SpecSourceValidationException.Violation(
              "selectionRules", "All regular files under the root are selected"));
    }
    if (!violations.isEmpty()) {
      throw new SpecSourceValidationException(violations);
    }
  }

  @Override
  public SpecSyncEvent discover(SpecSource source, String cursor) {
    ReentrantLock lock = DISCOVERY_LOCKS.computeIfAbsent(source.getId(), id -> new ReentrantLock());
    lock.lock();
    try {
      Path directory = indexDirectory(source);
      try (FileChannel channel =
              FileChannel.open(
                  directory.resolve(DISCOVERY_LOCK_FILENAME),
                  StandardOpenOption.CREATE,
                  StandardOpenOption.WRITE,
                  LinkOption.NOFOLLOW_LINKS);
          FileLock ignored = channel.lock()) {
        return discoverLocked(source, cursor, directory);
      }
    } catch (IOException
        | UncheckedIOException
        | DateTimeParseException
        | IllegalArgumentException
        | SecurityException failure) {
      throw new SpecSourceException(
          SpecSourceException.Code.DISCOVERY_FAILED,
          "Could not scan local source " + source.getRoot(),
          failure);
    } finally {
      lock.unlock();
    }
  }

  private SpecSyncEvent discoverLocked(SpecSource source, String cursor, Path directory)
      throws IOException {
    Instant input = cursor == null ? null : Instant.parse(cursor);
    Path changesFile = directory.resolve(CHANGES_FILENAME);
    List<String> storedChanges = readLines(changesFile);
    Map<String, FileStatus> previous = new TreeMap<>();
    Path previousIndex = null;
    if (!storedChanges.isEmpty()) {
      Instant lastDiscovery = Instant.parse(storedChanges.getFirst());
      previousIndex = statusIndex(directory, lastDiscovery);
      List<String> statusLines = readLines(previousIndex);
      if (statusLines.isEmpty()) {
        throw new IOException("Missing document index for discovery " + lastDiscovery);
      }
      String lastInput = statusLines.getFirst();
      for (String line : statusLines.subList(1, statusLines.size())) {
        String[] fields = line.split(FIELD_SEPARATOR, -1);
        if (fields.length != 3) {
          throw new IOException("Invalid document index row");
        }
        previous.put(decodePath(fields[0]), new FileStatus(Instant.parse(fields[1]), fields[2]));
      }
      if (Objects.equals(cursor, lastInput.isEmpty() ? null : lastInput)) {
        List<SpecSyncEvent.Change> changes = new ArrayList<>();
        for (String line : storedChanges.subList(1, storedChanges.size())) {
          String[] fields = line.split(FIELD_SEPARATOR, -1);
          if (fields.length != 2) {
            throw new IOException("Invalid discovery changes row");
          }
          String path = decodePath(fields[0]);
          SpecProcessingEvent event = SpecProcessingEvent.valueOf(fields[1]);
          changes.add(change(path, event, previous.get(path)));
        }
        return batch(source, lastDiscovery, changes);
      }
      if (!lastDiscovery.equals(input)
          || (!lastInput.isEmpty() && !input.isAfter(Instant.parse(lastInput)))) {
        throw new IOException("Cursor is outside the discovery window");
      }
    } else if (cursor != null) {
      throw new IOException("Cursor is outside the discovery window");
    }

    Map<String, FileStatus> current = scan(checkedRoot(source), directory);
    List<SpecSyncEvent.Change> changes = new ArrayList<>();
    current.forEach((path, status) -> {
      if (!previous.containsKey(path)) {
        changes.add(change(path, SpecProcessingEvent.NEW, status));
      } else if (!status.equals(previous.get(path))) {
        changes.add(change(path, SpecProcessingEvent.UPDATED, status));
      }
    });
    changes.sort(
        Comparator.comparing(SpecSyncEvent.Change::updatedAt)
            .thenComparing(SpecSyncEvent.Change::externalId));
    previous.keySet().stream()
        .filter(path -> !current.containsKey(path))
        .map(path -> change(path, SpecProcessingEvent.DELETED, null))
        .forEach(changes::add);

    Instant now = Instant.now();
    Instant discovery = input != null && !now.isAfter(input) ? input.plusNanos(1) : now;
    publish(directory, changesFile, previousIndex, cursor, discovery, current, changes);
    return batch(source, discovery, changes);
  }

  private Map<String, FileStatus> scan(Path root, Path indexDirectory) throws IOException {
    Map<String, FileStatus> current = new TreeMap<>();
    try (Stream<Path> paths = Files.walk(root)) {
      for (Path path : (Iterable<Path>) paths::iterator) {
        if (path.startsWith(indexDirectory)) {
          continue;
        }
        BasicFileAttributes attributes = attributes(path);
        if (attributes.isRegularFile()) {
          current.put(
              root.relativize(path).toString(),
              new FileStatus(attributes.lastModifiedTime().toInstant(), contentHash(path)));
        }
      }
    }
    return current;
  }

  private String contentHash(Path path) throws IOException {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      try (DigestInputStream content =
          new DigestInputStream(Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS), digest)) {
        content.transferTo(OutputStream.nullOutputStream());
      }
      return HexFormat.of().formatHex(digest.digest());
    } catch (NoSuchAlgorithmException failure) {
      throw new IOException("SHA-256 is unavailable", failure);
    }
  }

  private SpecSyncEvent.Change change(String path, SpecProcessingEvent event, FileStatus status) {
    return SpecSyncEvent.Change.builder()
        .externalId(path)
        .event(event)
        .updatedAt(status == null ? null : status.updatedAt())
        .externalHash(status == null ? null : status.hash())
        .build();
  }

  private SpecSyncEvent batch(
      SpecSource source, Instant discovery, List<SpecSyncEvent.Change> changes) {
    return SpecSyncEvent.builder()
        .specSourceId(source.getId())
        .cursor(discovery.toString())
        .hasNext(false)
        .changes(changes)
        .build();
  }

  private Path indexDirectory(SpecSource source) throws IOException {
    Path dataRoot = storageConfig.dataPath().toRealPath();
    Path workspace = dataRoot.resolve(source.getWorkspaceId().toString());
    if (!Files.isDirectory(workspace, LinkOption.NOFOLLOW_LINKS)) {
      throw new IOException("Workspace must be a directory: " + workspace);
    }
    Path directory = workspace;
    for (Path component : Path.of("source-providers", "local-files", source.getId().toString())) {
      directory = directory.resolve(component);
      if (Files.notExists(directory, LinkOption.NOFOLLOW_LINKS)) {
        try {
          Files.createDirectory(directory);
        } catch (FileAlreadyExistsException ignored) {
          // Another source may have created a shared parent directory.
        }
      }
      if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
        throw new IOException("Index path must be a directory: " + directory);
      }
    }
    return directory;
  }

  private record FileStatus(Instant updatedAt, String hash) {}

  private Path statusIndex(Path directory, Instant discovery) {
    return directory.resolve(
        "index-" + discovery.getEpochSecond() + "-" + discovery.getNano() + ".txt");
  }

  private List<String> readLines(Path file) throws IOException {
    if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
      return List.of();
    }
    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
      throw new IOException("Index must be a regular file: " + file);
    }
    List<String> lines = Files.readAllLines(file);
    if (lines.isEmpty()) {
      throw new IOException("Index has no cursor line: " + file);
    }
    return lines;
  }

  private void publish(
      Path directory,
      Path changesFile,
      Path previousIndex,
      String cursor,
      Instant discovery,
      Map<String, FileStatus> current,
      List<SpecSyncEvent.Change> changes)
      throws IOException {
    List<String> statusLines = new ArrayList<>();
    statusLines.add(Objects.toString(cursor, ""));
    current.forEach((path, status) ->
        statusLines.add(
            String.join(
                FIELD_SEPARATOR, encodePath(path), status.updatedAt().toString(), status.hash())));
    List<String> changeLines = new ArrayList<>();
    changeLines.add(discovery.toString());
    changes.forEach(change ->
        changeLines.add(
            String.join(FIELD_SEPARATOR, encodePath(change.externalId()), change.event().name())));

    // Replacing the changes file publishes the matching, already-written document index.
    Path index = statusIndex(directory, discovery);
    writeAtomically(index, statusLines);
    try {
      writeAtomically(changesFile, changeLines);
    } catch (IOException failure) {
      deleteObsoleteIndex(index);
      throw failure;
    }
    if (previousIndex != null) {
      deleteObsoleteIndex(previousIndex);
    }
  }

  private void deleteObsoleteIndex(Path index) {
    try {
      Files.deleteIfExists(index);
    } catch (IOException | SecurityException ignored) {
      // The changes file selects the active index, so an obsolete file cannot affect replay.
    }
  }

  private void writeAtomically(Path file, List<String> lines) throws IOException {
    Path temporary = Files.createTempFile(file.getParent(), "index-", ".tmp");
    try {
      Files.write(temporary, lines);
      Files.move(
          temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(temporary);
    }
  }

  private String encodePath(String path) {
    return path.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A").replace("\t", "%09");
  }

  private String decodePath(String path) {
    return path.replace("%09", "\t").replace("%0D", "\r").replace("%0A", "\n").replace("%25", "%");
  }

  @Override
  public ResettableFile read(SpecSource source, String externalId, String cursor)
      throws SpecSourceReadException {
    try {
      Path root = checkedRoot(source);
      Path relativePath = Path.of(externalId);
      Path path = root.resolve(relativePath).normalize();
      if (relativePath.isAbsolute() || !path.startsWith(root) || path.equals(root)) {
        throw readFailure(SpecSourceReadException.Code.EXCLUDED, externalId, null);
      }
      BasicFileAttributes attributes = attributes(path);
      if (!attributes.isRegularFile() || !path.equals(path.toRealPath())) {
        throw readFailure(SpecSourceReadException.Code.EXCLUDED, externalId, null);
      }
      return snapshot(path);
    } catch (NoSuchFileException failure) {
      return null;
    } catch (AccessDeniedException | SecurityException failure) {
      throw readFailure(SpecSourceReadException.Code.ACCESS_DENIED, externalId, failure);
    } catch (InvalidPathException failure) {
      throw readFailure(SpecSourceReadException.Code.EXCLUDED, externalId, failure);
    } catch (IOException failure) {
      throw readFailure(SpecSourceReadException.Code.READ_FAILED, externalId, failure);
    }
  }

  private ResettableFile snapshot(Path path) throws IOException {
    String name = path.getFileName().toString();
    int extensionStart = name.lastIndexOf('.');
    String suffix = extensionStart < 0 ? "" : name.substring(extensionStart);
    ResettableTempFile snapshot = ResettableTempFile.create("spec-read-", suffix);
    try {
      try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
        Files.copy(input, snapshot.path(), StandardCopyOption.REPLACE_EXISTING);
      }
      return snapshot;
    } catch (IOException | RuntimeException failure) {
      try {
        snapshot.close();
      } catch (IOException cleanupFailure) {
        failure.addSuppressed(cleanupFailure);
      }
      throw failure;
    }
  }

  private Path checkedRoot(SpecSource source) throws IOException {
    String root = source.getRoot();
    if (root == null || root.isBlank()) {
      throw new IllegalArgumentException("Provide a local directory path");
    }
    Path path = Path.of(root).toAbsolutePath().normalize();
    if (!attributes(path).isDirectory() || !path.equals(path.toRealPath())) {
      throw new IOException("Root must be a directory with no symbolic links: " + path);
    }
    return path;
  }

  private BasicFileAttributes attributes(Path path) throws IOException {
    return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
  }

  private SpecSourceReadException readFailure(
      SpecSourceReadException.Code code, String externalId, Throwable cause) {
    return new SpecSourceReadException(code, "Could not read local item " + externalId, cause);
  }
}
