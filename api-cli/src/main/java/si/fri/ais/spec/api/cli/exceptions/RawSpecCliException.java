package si.fri.ais.spec.api.cli.exceptions;

import lombok.Getter;

@Getter
public class RawSpecCliException extends RuntimeException {
    public enum Code {
        LOCATOR_REQUIRED, PUBLICATION_UNAVAILABLE, NO_PUBLICATIONS, CONTENT_UNAVAILABLE,
        REVISION_REQUIRED, REVISION_UNAVAILABLE, CONTENT_READ_FAILED, HISTORY_READ_FAILED
    }

    private final Code code;

    public RawSpecCliException(Code code) {
        this(code, null);
    }

    public RawSpecCliException(Code code, Throwable cause) {
        super(code.name(), cause);
        this.code = code;
    }
}
