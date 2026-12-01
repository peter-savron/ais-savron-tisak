package si.fri.ais.common.core.services;

import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.tika.mime.MediaType;
import org.apache.tika.mime.MediaTypeRegistry;
import si.fri.ais.common.core.ports.outgoing.FileProcessor;

@ApplicationScoped
public class ConverterPlainTextImpl implements FileProcessor.Converter {
  private static final String JSON_SUFFIX = "+json";
  private final MediaTypeRegistry mediaTypeRegistry = MediaTypeRegistry.getDefaultRegistry();

  @Override
  public boolean accepts(String mimeType) {
    MediaType mediaType = mediaTypeRegistry.normalize(MediaType.parse(mimeType));
    return mediaType != null
        && (mediaTypeRegistry.isInstanceOf(mediaType, MediaType.TEXT_PLAIN)
            || mediaType.getSubtype().endsWith(JSON_SUFFIX));
  }

  @Override
  public int priority() {
    return Integer.MAX_VALUE;
  }

  @Override
  public String convert(Path file, String inputMimeType, OutputStream destination)
      throws IOException {
    Files.copy(file, destination);
    return inputMimeType;
  }
}
