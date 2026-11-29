package si.fri.ais.spec.core.exceptions;

/** Failure to read or parse the source for chunking. */
public class ChunkingException extends RuntimeException {
    public enum Code {
        READ_FAILED,
        PARSE_FAILED
    }

    private final Code code;

    public ChunkingException(Code code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public Code getCode() {
        return code;
    }
}
