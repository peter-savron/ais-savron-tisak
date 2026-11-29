package si.fri.ais.spec.integrations.local;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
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
      List<SpecSyncEvent.Change> changes = new ArrayList<>();
      try (Stream<Path> paths = Files.walk(root)) {
        for (Path path : (Iterable<Path>) paths::iterator) {
          BasicFileAttributes attributes = attributes(path);
          Instant updatedAt = attributes.lastModifiedTime().toInstant();
          if (attributes.isRegularFile() && updatedAt.isAfter(lastUpdate)) {
            changes.add(
                SpecSyncEvent.Change.builder()
                    .event(SpecProcessingEvent.UPDATED)
                    .externalId(root.relativize(path).toString())
                    .updatedAt(updatedAt)
                    .build());
          }
        }
      }
      changes.sort(
          Comparator.comparing(SpecSyncEvent.Change::updatedAt)
              .thenComparing(SpecSyncEvent.Change::externalId));
      return SpecSyncEvent.builder()
          .specSourceId(source.getId())
          .cursor((changes.isEmpty() ? lastUpdate : changes.getLast().updatedAt()).toString())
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
