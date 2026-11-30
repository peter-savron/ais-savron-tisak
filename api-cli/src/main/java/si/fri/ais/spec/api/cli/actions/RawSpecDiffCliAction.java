package si.fri.ais.spec.api.cli.actions;

import jakarta.enterprise.context.Dependent;
import java.io.PrintWriter;
import java.util.List;
import picocli.CommandLine;
import si.fri.ais.spec.api.cli.RawSpecCliAction;
import si.fri.ais.spec.api.cli.RawSpecCliVisualization;
import si.fri.ais.spec.api.cli.exceptions.RawSpecCliException;
import si.fri.ais.spec.core.models.RawSpecRevision;
import si.fri.ais.spec.core.models.Spec;
import si.fri.ais.spec.core.models.SpecDiff;
import si.fri.ais.spec.core.models.SpecSourceContext;
import si.fri.ais.spec.core.ports.outgoing.RawSpecService;
import si.fri.ais.workspace.core.models.WorkspaceContext;

import static si.fri.ais.spec.api.cli.exceptions.RawSpecCliException.Code.REVISION_UNAVAILABLE;

@Dependent
@CommandLine.Command(name = "diff", description = "Show base values of fields changed between revisions", mixinStandardHelpOptions = true)
public class RawSpecDiffCliAction implements RawSpecCliAction {

    private static final String SELECT_BASE = "Select the base revision:";
    private static final String SELECT_TARGET = "Select the target revision:";
    private final RawSpecCliResolver resolver;
    private final RawSpecService rawSpecService;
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

    @CommandLine.Option(names = "--base", description = "Base revision cursor or number from history")
    private String base;

    @CommandLine.Option(names = "--target", description = "Target revision cursor or number from history")
    private String target;

    public RawSpecDiffCliAction(RawSpecCliResolver resolver, RawSpecService rawSpecService,
                               RawSpecCliVisualization visualization) {
        this.resolver = resolver;
        this.rawSpecService = rawSpecService;
        this.visualization = visualization;
    }

    @Override
    public void run() {
        boolean interactive = resolver.interactive(noInteractive);
        SpecSourceContext specSourceContext = resolver.source(user, workspace, name, interactive);
        Spec spec = resolver.publication(specSourceContext, locator, interactive);
        WorkspaceContext workspaceContext = new WorkspaceContext(specSourceContext.userId(), specSourceContext.workspaceId());
        List<RawSpecRevision> revisions = resolver.revisions(workspaceContext, spec);
        String baseCursor = resolver.revisionCursor(revisions, base, interactive, SELECT_BASE);
        String targetCursor = resolver.revisionCursor(revisions, target, interactive, SELECT_TARGET);
        SpecDiff specDiff = rawSpecService.diff(workspaceContext, spec.getId(), baseCursor, targetCursor)
                .orElseThrow(() -> new RawSpecCliException(REVISION_UNAVAILABLE));
        PrintWriter out = commandSpec.commandLine().getOut();
        visualization.freshness(out, spec);
        // TODO: Display changed metadata with base and target values and a text diff of the normalized content.
        visualization.diff(out, specDiff);
    }
}
