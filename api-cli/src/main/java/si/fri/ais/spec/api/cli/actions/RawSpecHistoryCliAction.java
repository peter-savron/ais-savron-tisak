package si.fri.ais.spec.api.cli.actions;

import jakarta.enterprise.context.Dependent;
import java.io.PrintWriter;
import java.util.List;
import picocli.CommandLine;
import si.fri.ais.spec.api.cli.RawSpecCliAction;
import si.fri.ais.spec.api.cli.RawSpecCliVisualization;
import si.fri.ais.spec.core.models.RawSpecRevision;
import si.fri.ais.spec.core.models.Spec;
import si.fri.ais.spec.core.models.SpecSourceContext;
import si.fri.ais.workspace.core.models.WorkspaceContext;

@Dependent
@CommandLine.Command(name = "history", description = "List publication revisions", mixinStandardHelpOptions = true)
public class RawSpecHistoryCliAction implements RawSpecCliAction {
    private final RawSpecCliResolver resolver;
    private final RawSpecCliVisualization visualization;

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

    @CommandLine.Option(names = "--locator", description = "Source-scoped publication locator")
    private String locator;

    public RawSpecHistoryCliAction(RawSpecCliResolver resolver, RawSpecCliVisualization visualization) {
        this.resolver = resolver;
        this.visualization = visualization;
    }

    @Override
    public void run() {
        boolean interactive = resolver.interactive(noInteractive);
        SpecSourceContext specSourceContext = resolver.source(user, workspace, name, interactive);
        Spec spec = resolver.publication(specSourceContext, locator, interactive);
        WorkspaceContext workspaceContext = new WorkspaceContext(specSourceContext.userId(), specSourceContext.workspaceId());
        List<RawSpecRevision> revisions = resolver.revisions(workspaceContext, spec);
        PrintWriter out = commandSpec.commandLine().getOut();
        visualization.freshness(out, spec);
        visualization.history(out, revisions);
    }
}
