package si.fri.ais.spec.api.cli.actions;

import jakarta.enterprise.context.Dependent;
import java.io.PrintWriter;
import picocli.CommandLine;
import si.fri.ais.spec.api.cli.SpecSourceCliAction;
import si.fri.ais.spec.core.models.SpecSource;
import si.fri.ais.workspace.core.models.Workspace;
import si.fri.ais.workspace.core.models.WorkspaceContext;

@Dependent
@CommandLine.Command(name = "get", description = "Show a specification source", mixinStandardHelpOptions = true)
public class SpecSourceGetCliAction implements SpecSourceCliAction {
    private final SpecSourceCliResolver resolver;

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

    public SpecSourceGetCliAction(SpecSourceCliResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    public void run() {
        boolean interactive = resolver.interactive(noInteractive);
        Workspace selectedWorkspace = resolver.workspace(user, workspace, interactive);
        WorkspaceContext workspaceContext = new WorkspaceContext(selectedWorkspace.getOwnerId(), selectedWorkspace.getId());
        SpecSource selected = resolver.source(workspaceContext, name, interactive, SpecSourceCliResolver.Selection.ALL);
        SpecSource source = resolver.get(resolver.context(workspaceContext, selected));
        out().printf("Name: %s%nWorkspace: %s%nStatus: %s%nType: %s%nRoot: %s%nPotentially stale: %s%n",
                source.getName(), selectedWorkspace.getName(), source.getStatus(), source.getType(),
                source.getRoot(), source.isPotentiallyStale());
        if (source.getPartition() != null) {
            out().printf("Subfolder: %s%n", source.getPartition());
        }
        source.getSelectionRules().forEach(rule -> out().printf("Selection rule: %s%n", rule));
    }

    private PrintWriter out() {
        return commandSpec.commandLine().getOut();
    }
}
