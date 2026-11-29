package si.fri.ais.spec.api.cli.exceptions;

import jakarta.enterprise.context.ApplicationScoped;
import lombok.extern.jbosslog.JBossLog;
import picocli.CommandLine;
import si.fri.ais.common.api.cli.exceptions.CliExceptionMapper;

import static si.fri.ais.common.core.utils.MainApplicationValues.MAX_PASSWORD_LENGTH;
import static si.fri.ais.common.core.utils.MainApplicationValues.MIN_PASSWORD_LENGTH;
import static si.fri.ais.workspace.api.cli.exceptions.WorkspaceCliExceptionMapper.NAME_RULES;

@JBossLog
@ApplicationScoped
public class SpecSourceCliExceptionMapper implements CliExceptionMapper {
    @Override
    public boolean canHandle(Throwable exception) {
        return exception instanceof SpecSourceCliException;
    }

    @Override
    public int handle(Throwable exception, CommandLine command, CommandLine.ParseResult parseResult) {
        SpecSourceCliException failure = (SpecSourceCliException) exception;
        String message = switch (failure.getCode()) {
            case INVALID_NAME -> "Invalid %s. %s".formatted(failure.getReference(), NAME_RULES);
            case USER_UNAVAILABLE -> "User %s was not found.".formatted(failure.getReference());
            case LOGIN_REQUIRED -> "Run 'user login --name %s' and retry.".formatted(failure.getReference());
            case WORKSPACE_REQUIRED -> "Supply --workspace to select a workspace.";
            case WORKSPACE_UNAVAILABLE -> "Workspace unavailable. Supply an accessible workspace with --workspace.";
            case NO_WORKSPACES -> "You have no workspaces to select.";
            case NAME_REQUIRED -> "Supply the source name with --name.";
            case SOURCE_UNAVAILABLE -> "Source not found in the selected workspace.";
            case NO_SOURCES -> "The workspace has no sources to select.";
            case NO_ACTIVE_SOURCES -> "The workspace has no active sources to select.";
            case NO_DELETABLE_SOURCES -> "The workspace has no sources available for deletion. Wait for any sync to finish.";
            case ROOT_REQUIRED -> "Supply a nonblank source root with --root.";
            case EDIT_REQUIRED -> "Supply at least one of --root, --subfolder, or --clear-subfolder.";
            case PASSWORD_REQUIRED -> "Supply --password when a terminal is unavailable.";
            case INVALID_PASSWORD -> "Use %d to %d ASCII letters, digits, or punctuation for --password."
                    .formatted(MIN_PASSWORD_LENGTH, MAX_PASSWORD_LENGTH);
            case SYNC_IN_PROGRESS -> "A sync is in progress for this source. Retry after it finishes.";
            case MARKED_FOR_DELETION -> "The source is marked for deletion. Retry its delete command to finish cleanup.";
            case CLEANUP_FAILED -> "Deletion could not finish for source %s. Retry the same delete command."
                    .formatted(failure.getReference());
            case SYNC_FAILED -> "Synchronization stopped after a failed batch. Review the reported outcomes.";
            case PROVIDER_TYPE_REQUIRED -> "Supply a provider type with --type. Run spec-source list-providers to see available types.";
            case NO_PROVIDERS -> "No source providers are configured.";
        };
        log.info("Spec source CLI command failed.", exception);
        command.getErr().println("Error: " + message);
        return CommandLine.ExitCode.SOFTWARE;
    }
}
