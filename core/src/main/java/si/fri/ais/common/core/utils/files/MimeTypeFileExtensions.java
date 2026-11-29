package si.fri.ais.common.core.utils.files;

import java.util.Optional;
import org.apache.tika.mime.MimeType;
import org.apache.tika.mime.MimeTypeException;
import org.apache.tika.mime.MimeTypes;

/** Looks up preferred file extensions from Apache Tika's registered MIME types. */
public final class MimeTypeFileExtensions {
  private MimeTypeFileExtensions() {}

  /**
   * Returns the preferred extension including its leading dot. MIME aliases and parameters are
   * supported. Missing, invalid, or unregistered types and types without an extension return empty.
   */
  public static Optional<String> extensionFor(String mimeType) {
    if (mimeType == null || mimeType.isBlank()) {
      return Optional.empty();
    }
    try {
      return Optional.ofNullable(MimeTypes.getDefaultMimeTypes().getRegisteredMimeType(mimeType.strip()))
          .map(MimeType::getExtension)
          .filter(extension -> !extension.isEmpty());
    } catch (MimeTypeException invalidMimeType) {
      return Optional.empty();
    }
  }
}
