package si.fri.ais.spec.api.cli.actions;

import jakarta.enterprise.context.Dependent;
import java.io.PrintWriter;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import picocli.CommandLine;
import si.fri.ais.common.api.cli.CliListPrinter;
import si.fri.ais.spec.api.cli.SpecSourceCliAction;
import si.fri.ais.spec.api.cli.exceptions.SpecSourceCliException;
import si.fri.ais.spec.core.models.SpecProcessingEvent;
import si.fri.ais.spec.core.models.SpecSource;
import si.fri.ais.spec.core.models.SpecSourceContext;
import si.fri.ais.spec.core.models.SpecSyncResult;
import si.fri.ais.spec.core.ports.outgoing.SpecSourceService;
import si.fri.ais.workspace.core.models.Workspace;
import si.fri.ais.workspace.core.models.WorkspaceContext;

@Dependent
@CommandLine.Command(name = "sync", description = "Synchronize a specification source", mixinStandardHelpOptions = true)
public class SpecSourceSyncCliAction implements SpecSourceCliAction {
    private final SpecSourceCliResolver resolver;
    private final SpecSourceService sources;
    private final CliListPrinter listPrinter;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec commandSpec;

    @CommandLine.Option(names = {"-u", "--user"}, description = "Acting logged-in user")
    private String user;

    @CommandLine.Option(names = {"-w", "--workspace"}, description = "Workspace name")
    private String workspace;

    @CommandLine.Option(names = {"-n", "--name"}, description = "Source name")
    private String name;

    @CommandLine.Option(names = {"-I", "--no-interactive"}, description = "Disable interactive prompts")
    private boolean noInteractive;

    @CommandLine.Option(names = "--show-files", split = ",", paramLabel = "<event>",
            description = "Show filenames for these events: ${COMPLETION-CANDIDATES}")
    private Set<SpecProcessingEvent> filenameEvents = Set.of();

    public SpecSourceSyncCliAction(SpecSourceCliResolver resolver,
                                   SpecSourceService sources, CliListPrinter listPrinter) {
        this.resolver = resolver;
        this.sources = sources;
        this.listPrinter = listPrinter;
    }

    @Override
    public void run() {
        boolean interactive = resolver.interactive(noInteractive);
        Workspace selectedWorkspace = resolver.workspace(user, workspace, interactive);
        WorkspaceContext workspaceContext = new WorkspaceContext(selectedWorkspace.getOwnerId(), selectedWorkspace.getId());
        SpecSource source = resolver.source(workspaceContext, name, interactive, SpecSourceCliResolver.Selection.ACTIVE);
        resolver.requireWritable(source, false);
        SpecSourceContext sourceContext = resolver.context(workspaceContext, source);
        List<SpecSyncResult> results = sources.sync(sourceContext);
        String cursor = sources.get(sourceContext).map(SpecSource::getLastSyncCursor).orElse("(unavailable)");
        printSyncReport(cursor, results);
        if (results.stream().anyMatch(result -> !result.status().isSuccess())) {
            throw new SpecSourceCliException(SpecSourceCliException.Code.SYNC_FAILED);
        }
    }

    private void printSyncReport(String cursor, List<SpecSyncResult> results) {
        PrintWriter out = out();
        out.printf("Sync: %s%n", cursor);
        Map<SpecProcessingEvent, List<SpecSyncResult.Change>> changesByEvent = results.stream()
                .flatMap(result -> result.changes().stream())
                .collect(Collectors.groupingBy(SpecSyncResult.Change::event,
                        () -> new EnumMap<>(SpecProcessingEvent.class), Collectors.toList()));
        changesByEvent.forEach((event, changes) -> {
            String label = switch (event) {
                case NEW -> "New";
                case UPDATED -> "Updated";
                case MOVED -> "Moved";
                case REINTEGRATED -> "Reintegrated";
                case DELETED -> "Deleted";
                case NO_CHANGE -> "Unchanged";
            };
            out.printf(" %s: %d%n", label, changes.size());
            if (filenameEvents.contains(event)) {
                String marker = commandSpec.commandLine().getColorScheme().ansi().string(switch (event) {
                    case NEW, REINTEGRATED -> "@|green +|@";
                    case UPDATED -> "@|yellow ~|@";
                    case MOVED -> "@|cyan >|@";
                    case DELETED -> "@|red -|@";
                    case NO_CHANGE -> "@|white =|@";
                });
                List<String> filenames = changes.stream()
                        .filter(change -> change.filename() != null && !change.filename().isBlank())
                        .map(change -> "%s %s (%s)".formatted(marker, change.filename(), change.outcome()))
                        .toList();
                listPrinter.printList(out, filenames, 2);
            }
        });
        int batch = 0;
        for (SpecSyncResult result : results) {
            out.printf("Batch %d: %s%n", ++batch, result.status());
        }
    }

    private PrintWriter out() {
        return commandSpec.commandLine().getOut();
    }
}
