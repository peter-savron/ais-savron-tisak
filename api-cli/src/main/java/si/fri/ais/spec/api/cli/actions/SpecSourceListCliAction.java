package si.fri.ais.spec.api.cli.actions;

import jakarta.enterprise.context.Dependent;
import java.io.PrintWriter;
import java.util.Comparator;
import java.util.List;
import picocli.CommandLine;
import si.fri.ais.common.api.cli.CliListPrinter;
import si.fri.ais.spec.api.cli.SpecSourceCliAction;
import si.fri.ais.spec.core.models.SpecSource;
import si.fri.ais.spec.core.ports.outgoing.SpecSourceService;
import si.fri.ais.workspace.core.models.Workspace;
import si.fri.ais.workspace.core.models.WorkspaceContext;

@Dependent
@CommandLine.Command(name = "list", description = "List specification sources", mixinStandardHelpOptions = true)
public class SpecSourceListCliAction implements SpecSourceCliAction {
    private final SpecSourceCliResolver resolver;
    private final SpecSourceService sources;
    private final CliListPrinter listPrinter;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec commandSpec;

    @CommandLine.Option(names = {"-u", "--user"}, description = "Acting logged-in user")
    private String user;

    @CommandLine.Option(names = {"-w", "--workspace"}, description = "Workspace name")
    private String workspace;

    @CommandLine.Option(names = {"-I", "--no-interactive"}, description = "Disable interactive prompts")
    private boolean noInteractive;

    public SpecSourceListCliAction(SpecSourceCliResolver resolver,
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
        List<String> entries = sources.list(workspaceContext).stream()
                .sorted(Comparator.comparing(SpecSource::getName))
                .map(source -> "%s\t%s\t%s\tpotentiallyStale=%s".formatted(
                        source.getName(), source.getType(), source.getStatus(), source.isPotentiallyStale()))
                .toList();
        listPrinter.printList(out(), entries, 0);
    }

    private PrintWriter out() {
        return commandSpec.commandLine().getOut();
    }
}
