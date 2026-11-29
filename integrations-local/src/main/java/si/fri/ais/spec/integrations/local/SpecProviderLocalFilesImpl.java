package si.fri.ais.spec.integrations.local;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import si.fri.ais.common.core.config.StorageConfig;
import si.fri.ais.common.core.utils.files.ResettableFile;
import si.fri.ais.common.core.utils.files.ResettablePermFile;
import si.fri.ais.spec.core.exceptions.SpecSourceException;
import si.fri.ais.spec.core.exceptions.SpecSourceReadException;
import si.fri.ais.spec.core.exceptions.SpecSourceValidationException;
import si.fri.ais.spec.core.models.SpecProcessingEvent;
import si.fri.ais.spec.core.models.SpecSource;
import si.fri.ais.spec.core.models.SpecSyncEvent;
import si.fri.ais.spec.core.ports.outgoing.SpecProvider;

@ApplicationScoped
@Named("LOCAL_FILES")
public class SpecProviderLocalFilesImpl implements SpecProvider {

  private static final String INDEX_FILENAME = "index.txt";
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
    try {
      Instant lastUpdate = cursor == null ? Instant.MIN : Instant.parse(cursor);
      Path root = checkedRoot(source);
      Path indexDirectory = indexDirectory(source);
      Path index = indexDirectory.resolve(INDEX_FILENAME);
      Set<String> unvisited = readIndex(index);
      Set<String> visited = new TreeSet<>();
      List<SpecSyncEvent.Change> changes = new ArrayList<>();
      try (Stream<Path> paths = Files.walk(root)) {
        for (Path path : (Iterable<Path>) paths::iterator) {
          if (path.startsWith(indexDirectory)) {
            continue;
          }
          BasicFileAttributes attributes = attributes(path);
          if (!attributes.isRegularFile()) {
            continue;
          }
          String externalId = root.relativize(path).toString();
          visited.add(externalId);
          unvisited.remove(externalId);
          Instant updatedAt = attributes.lastModifiedTime().toInstant();
          if (updatedAt.isAfter(lastUpdate)) {
            changes.add(
                SpecSyncEvent.Change.builder()
                    .event(SpecProcessingEvent.UPDATED)
                    .externalId(externalId)
                    .updatedAt(updatedAt)
                    .build());
          }
        }
      }
      changes.sort(
          Comparator.comparing(SpecSyncEvent.Change::updatedAt)
              .thenComparing(SpecSyncEvent.Change::externalId));
      Instant nextUpdate = changes.isEmpty() ? lastUpdate : changes.getLast().updatedAt();
      for (String externalId : unvisited.stream().sorted().toList()) {
        changes.add(
            SpecSyncEvent.Change.builder()
                .event(SpecProcessingEvent.DELETED)
                .externalId(externalId)
                .build());
      }
      writeIndex(index, visited);
      return SpecSyncEvent.builder()
          .specSourceId(source.getId())
          .cursor(nextUpdate.toString())
          .hasNext(false)
          .changes(changes)
          .build();
    } catch (IOException
        | UncheckedIOException
        | DateTimeParseException
        | IllegalArgumentException
        | SecurityException failure) {
      throw new SpecSourceException(
          SpecSourceException.Code.DISCOVERY_FAILED,
          "Could not scan local source " + source.getRoot(),
          failure);
    }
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

  private Set<String> readIndex(Path index) throws IOException {
    Set<String> paths = new HashSet<>();
    if (Files.notExists(index, LinkOption.NOFOLLOW_LINKS)) {
      return paths;
    }
    if (!Files.isRegularFile(index, LinkOption.NOFOLLOW_LINKS)) {
      throw new IOException("Index must be a regular file: " + index);
    }
    try (Stream<String> lines = Files.lines(index)) {
      lines.map(line -> line.replace("%0D", "\r").replace("%0A", "\n").replace("%25", "%"))
          .forEach(paths::add);
    }
    return paths;
  }

  private void writeIndex(Path index, Set<String> paths) throws IOException {
    Path temporary = Files.createTempFile(index.getParent(), "index-", ".tmp");
    try {
      Files.write(
          temporary,
          paths.stream()
              .map(path -> path.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A"))
              .toList());
      Files.move(
          temporary, index, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } finally {
      Files.deleteIfExists(temporary);
    }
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
      if (cursor != null
          && !attributes.lastModifiedTime().toInstant().isAfter(Instant.parse(cursor))) {
        // NOTE: this means last updated is before cursor - this should be an unreachable state
        throw readFailure(SpecSourceReadException.Code.VERSION_CHANGED, externalId, null);
      }
      return new ResettablePermFile(path);
    } catch (NoSuchFileException failure) {
      throw readFailure(SpecSourceReadException.Code.MISSING, externalId, failure);
    } catch (AccessDeniedException | SecurityException failure) {
      throw readFailure(SpecSourceReadException.Code.ACCESS_DENIED, externalId, failure);
    } catch (InvalidPathException failure) {
      throw readFailure(SpecSourceReadException.Code.EXCLUDED, externalId, failure);
    } catch (IOException | DateTimeParseException failure) {
      throw readFailure(SpecSourceReadException.Code.READ_FAILED, externalId, failure);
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
