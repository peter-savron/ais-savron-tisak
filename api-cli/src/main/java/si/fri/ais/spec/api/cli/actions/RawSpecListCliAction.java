package si.fri.ais.spec.api.cli.actions;

import jakarta.enterprise.context.Dependent;
import java.io.PrintWriter;
import java.util.List;
import picocli.CommandLine;
import si.fri.ais.spec.api.cli.RawSpecCliAction;
import si.fri.ais.spec.api.cli.RawSpecCliVisualization;
import si.fri.ais.spec.core.models.Spec;
import si.fri.ais.spec.core.models.SpecSourceContext;
import si.fri.ais.spec.core.ports.outgoing.RawSpecService;

@Dependent
@CommandLine.Command(name = "list", description = "List active publications", mixinStandardHelpOptions = true)
public class RawSpecListCliAction implements RawSpecCliAction {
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

    public RawSpecListCliAction(RawSpecCliResolver resolver, RawSpecService rawSpecService,
                               RawSpecCliVisualization visualization) {
        this.resolver = resolver;
        this.rawSpecService = rawSpecService;
        this.visualization = visualization;
    }

    @Override
    public void run() {
        boolean interactive = resolver.interactive(noInteractive);
        SpecSourceContext specSourceContext = resolver.source(user, workspace, name, interactive);
        List<Spec> publications = rawSpecService.publications(specSourceContext);
        PrintWriter out = commandSpec.commandLine().getOut();
        publications.forEach(spec -> visualization.summary(out, spec));
    }
}
