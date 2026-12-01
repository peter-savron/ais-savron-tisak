package si.fri.ais.common.core.ports.outgoing;

import java.io.InputStream;
import java.util.List;
import si.fri.ais.spec.core.exceptions.ChunkingException;

/** Splits source text into chunks. Register each implementation with a stable CDI name. */
public interface Chunker {
  /**
   * Reads the source from the stream's current position and splits it into ordered chunks.
   *
   * @param input the caller-owned UTF-8 stream, which remains open after the call
   * @return the chunks in source order, or an empty list for empty input
   * @throws ChunkingException if the input cannot be read or parsed
   */
  // TODO add config to be passed to chunker and metadata
  List<String> chunk(InputStream input);
}
