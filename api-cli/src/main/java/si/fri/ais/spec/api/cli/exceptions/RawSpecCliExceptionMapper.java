package si.fri.ais.spec.api.cli.exceptions;

import jakarta.enterprise.context.ApplicationScoped;
import lombok.extern.jbosslog.JBossLog;
import picocli.CommandLine;
import si.fri.ais.common.api.cli.exceptions.CliExceptionMapper;

@ApplicationScoped
@JBossLog
public class RawSpecCliExceptionMapper implements CliExceptionMapper {
    @Override
    public boolean canHandle(Throwable exception) {
        return exception instanceof RawSpecCliException;
    }

    @Override
    public int handle(Throwable exception, CommandLine command, CommandLine.ParseResult parseResult) {
        RawSpecCliException failure = (RawSpecCliException) exception;
        String message = switch (failure.getCode()) {
            case LOCATOR_REQUIRED -> "Supply a publication locator with --locator.";
            case PUBLICATION_UNAVAILABLE -> "Publication unavailable. Run spec-raw list to check the source and locator.";
            case NO_PUBLICATIONS -> "The selected source has no active publications.";
            case CONTENT_UNAVAILABLE -> "Published text is unavailable for the selected item.";
            case REVISION_REQUIRED -> "Supply --base and --target using revision cursors or numbers from spec-raw history.";
            case REVISION_UNAVAILABLE -> "Revision unavailable. Run spec-raw history and choose from the listed revisions.";
            case HISTORY_READ_FAILED -> "Could not read publication history. Check the application log.";
            case CONTENT_READ_FAILED -> "Could not read the published text. Check the application log.";
        };
        if (failure.getCode() == RawSpecCliException.Code.CONTENT_READ_FAILED
                || failure.getCode() == RawSpecCliException.Code.HISTORY_READ_FAILED) {
            log.error(message, exception);
        } else {
            log.info("Raw specification CLI command failed.", exception);
        }
        command.getErr().println("Error: " + message);
        return CommandLine.ExitCode.SOFTWARE;
    }
}
