package si.fri.ais.common.core.ports.outgoing;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import si.fri.ais.spec.core.exceptions.DocumentProcessingException;

public interface FileProcessor {
  /**
   * Writes normalized text and returns its output MIME type. Leaves the caller's destination open.
   */
  @NotBlank
  String process(@NotNull Path file, @NotNull OutputStream destination)
      throws DocumentProcessingException;

  interface FileTypeDeterminer {
    @NotBlank
    String detect(@NotNull Path file) throws IOException;
  }

  interface Converter {
    boolean accepts(String mimeType);

    int priority();

    /** Convert the file with the detected input MIME type and return the output MIME type. */
    String convert(
        @NotNull Path file, @NotBlank String inputMimeType, @NotNull OutputStream destination)
        throws IOException, DocumentProcessingException;
  }
}
