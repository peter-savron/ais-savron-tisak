package si.fri.ais.spec.api.cli.exceptions;

import lombok.Getter;

@Getter
public class SpecSourceCliException extends RuntimeException {
    public enum Code {
        INVALID_NAME, USER_UNAVAILABLE, LOGIN_REQUIRED, WORKSPACE_REQUIRED, WORKSPACE_UNAVAILABLE,
        NO_WORKSPACES, NAME_REQUIRED, SOURCE_UNAVAILABLE, NO_SOURCES, NO_ACTIVE_SOURCES, NO_DELETABLE_SOURCES,
        ROOT_REQUIRED, EDIT_REQUIRED, PASSWORD_REQUIRED, INVALID_PASSWORD, SYNC_IN_PROGRESS,
        MARKED_FOR_DELETION, CLEANUP_FAILED, SYNC_FAILED, PROVIDER_TYPE_REQUIRED, NO_PROVIDERS
    }

    private final Code code;
    private final String reference;

    public SpecSourceCliException(Code code) {
        this(code, null);
    }

    public SpecSourceCliException(Code code, String reference) {
        this(code, reference, null);
    }

    public SpecSourceCliException(Code code, String reference, Throwable cause) {
        super(code.name(), cause);
        this.code = code;
        this.reference = reference;
    }
}
