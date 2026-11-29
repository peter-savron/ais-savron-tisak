package si.fri.ais.spec.api.cli.exceptions;

import jakarta.enterprise.context.ApplicationScoped;
import lombok.extern.jbosslog.JBossLog;
import picocli.CommandLine;
import si.fri.ais.common.api.cli.exceptions.CliExceptionMapper;
import si.fri.ais.spec.core.exceptions.SpecSourceException;
import si.fri.ais.spec.core.exceptions.SpecSourceValidationException;

@JBossLog
@ApplicationScoped
public class SpecSourceExceptionMapper implements CliExceptionMapper {
    @Override
    public boolean canHandle(Throwable exception) {
        return exception instanceof SpecSourceException;
    }

    @Override
    public int handle(Throwable exception, CommandLine command, CommandLine.ParseResult parseResult) {
        SpecSourceException failure = (SpecSourceException) exception;
        String message = switch (failure.getCode()) {
            case INVALID_CONFIGURATION -> "Invalid source configuration. Check the provider's root and subfolder requirements.";
            case UNSUPPORTED_SOURCE_TYPE -> "Unknown source type. Run spec-source list-providers, then supply an available type with --type.";
            case CONFLICTING_SUBFOLDER_OPTIONS -> "Choose either --subfolder or --clear-subfolder.";
            case SOURCE_BUSY -> "The source is busy. Wait for synchronization or finish any pending deletion.";
            case NAME_CONFLICT -> "A source with that name already exists in this workspace.";
            case WORKSPACE_UNAVAILABLE -> "The selected workspace is unavailable.";
            case USER_UNAVAILABLE -> "The acting user is unavailable. Check your login and retry.";
            case SOURCE_UNAVAILABLE -> "The selected source is unavailable.";
            case AMBIGUOUS_PROVIDER -> "More than one provider matches the source type. Check the application configuration.";
            case DISCOVERY_FAILED -> "Could not discover items. Check that the source root is accessible.";
            case SNAPSHOT_COMMIT_FAILED -> "Could not save the synchronized snapshot. Check the application log.";
            case UNCOMMITTED_WORK -> "This source has pending or failed staged items. Resolve them before starting a new sync.";
        };
        if (failure.getCode() == SpecSourceException.Code.AMBIGUOUS_PROVIDER
                || failure.getCode() == SpecSourceException.Code.SNAPSHOT_COMMIT_FAILED) {
            log.error("Spec source operation failed.", exception);
        } else {
            log.info("Spec source operation failed.", exception);
        }
        command.getErr().println("Error: " + message);
        if (failure.getCode() == SpecSourceException.Code.INVALID_CONFIGURATION
                && failure instanceof SpecSourceValidationException validation) {
            validation.getViolations().forEach(violation -> command.getErr().println("  " + switch (violation.propertyPath()) {
                case "root" -> "Root: use an accessible directory accepted by the source provider.";
                case "partition", "subfolder" -> "Subfolder: check provider support or include the directory in the root.";
                default -> "Check the provider's selection rules.";
            }));
        }
        return CommandLine.ExitCode.SOFTWARE;
    }
}
