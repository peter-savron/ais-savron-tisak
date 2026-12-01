package si.fri.ais.common.core.services;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.Comparator;
import lombok.RequiredArgsConstructor;
import lombok.extern.jbosslog.JBossLog;
import si.fri.ais.common.core.ports.outgoing.FileProcessor;
import si.fri.ais.spec.core.exceptions.DocumentProcessingException;

@ApplicationScoped
@RequiredArgsConstructor
@JBossLog
public class FileProcessorImpl implements FileProcessor {
  private final FileTypeDeterminer determiner;
  private final Instance<Converter> converters;

  @Override
  public String process(Path file, OutputStream destination) throws DocumentProcessingException {
    try {
      String mime = determiner.detect(file);
      log.debugf("Detected MIME type %s for file %s", mime, file);
      FileProcessor.Converter converter =
          converters.stream()
              .filter(c -> c.accepts(mime))
              .max(Comparator.comparingInt(Converter::priority))
              .orElseThrow(() -> new DocumentProcessingException("Unsupported format " + mime));
      BufferedOutputStream buffered = new BufferedOutputStream(destination);
      String format = converter.convert(file, mime, buffered);
      buffered.flush();
      return format;
    } catch (IOException e) {
      throw new DocumentProcessingException("I/O failed while processing document", e);
    }
  }
}
