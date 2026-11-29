package si.fri.ais.spec.integrations.local;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.treesitter.TSInputEncoding;
import org.treesitter.TSNode;
import org.treesitter.TSParser;
import org.treesitter.TSTree;
import org.treesitter.TreeSitterJava;
import si.fri.ais.spec.core.exceptions.ChunkingException;
import si.fri.ais.spec.core.ports.outgoing.Chunker;

/** Splits Java source at top-level syntax nodes, preserving text between nodes. */
@ApplicationScoped
@Named(ChunkerTreeSitterJavaImpl.NAME)
public class ChunkerTreeSitterJavaImpl implements Chunker {
    public static final String NAME = "TREE_SITTER_JAVA";
    private static final int PARSER_BUFFER_SIZE = 4096;

    @Override
    public List<String> chunk(InputStream input) {
        try {
            byte[] source = input.readAllBytes();
            if (source.length == 0) {
                return List.of();
            }
            return parseChunks(source);
        } catch (IOException exception) {
            throw new ChunkingException(ChunkingException.Code.READ_FAILED,
                    "Could not read source for chunking", exception);
        }
    }

    private List<String> parseChunks(byte[] source) {
        try (TreeSitterJava treeSitterJava = new TreeSitterJava();
             TSParser tsParser = new TSParser()) {
            if (!tsParser.setLanguage(treeSitterJava)) {
                throw new ChunkingException(ChunkingException.Code.PARSE_FAILED,
                        "Tree-sitter could not initialize the Java grammar", null);
            }

            try (TSTree tsTree = tsParser.parse(new byte[PARSER_BUFFER_SIZE], null,
                    (buffer, offset, position) -> {
                        int length = Math.min(buffer.length, source.length - offset);
                        System.arraycopy(source, offset, buffer, 0, length);
                        return length;
                    }, TSInputEncoding.TSInputEncodingUTF8)) {
                if (tsTree == null) {
                    throw new ChunkingException(ChunkingException.Code.PARSE_FAILED,
                            "Tree-sitter did not return a Java syntax tree", null);
                }

                TSNode root = tsTree.getRootNode();
                int childCount = root.getNamedChildCount();
                List<String> chunks = new ArrayList<>(Math.max(1, childCount));
                int start = 0;
                for (int index = 1; index < childCount; index++) {
                    int boundary = root.getNamedChild(index).getStartByte();
                    if (boundary > start) {
                        chunks.add(new String(source, start, boundary - start, StandardCharsets.UTF_8));
                        start = boundary;
                    }
                }
                chunks.add(new String(source, start, source.length - start, StandardCharsets.UTF_8));
                return chunks;
            }
        }
    }
}
