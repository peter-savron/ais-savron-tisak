package si.fri.ais.common.core.services;

import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.nio.file.Path;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.mime.MimeTypes;
import org.apache.tika.parser.ParseContext;
import si.fri.ais.common.core.ports.outgoing.FileProcessor;

@ApplicationScoped
public class FileTypeDeterminerTikaImpl implements FileProcessor.FileTypeDeterminer {
  private final MimeTypes mimeTypes = MimeTypes.getDefaultMimeTypes();

  @Override
  public String detect(Path file) throws IOException {
    Metadata metadata = new Metadata();
    try (TikaInputStream input = TikaInputStream.get(file, metadata)) {
      return mimeTypes.detect(input, metadata, new ParseContext()).getBaseType().toString();
      // Second option
      // MediaType.TEXT_PLAIN.equals(baseType)
      //                || registry.isSpecializationOf(baseType, MediaType.TEXT_PLAIN);
    }
  }
}
