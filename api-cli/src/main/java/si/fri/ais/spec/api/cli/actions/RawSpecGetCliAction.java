package si.fri.ais.spec.api.cli.actions;

import jakarta.enterprise.context.Dependent;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import picocli.CommandLine;
import si.fri.ais.spec.api.cli.RawSpecCliAction;
import si.fri.ais.spec.api.cli.RawSpecCliVisualization;
import si.fri.ais.spec.api.cli.exceptions.RawSpecCliException;
import si.fri.ais.spec.core.models.Spec;
import si.fri.ais.spec.core.models.SpecSourceContext;
import si.fri.ais.spec.core.ports.outgoing.RawSpecService;
import si.fri.ais.workspace.core.models.WorkspaceContext;

import static si.fri.ais.spec.api.cli.exceptions.RawSpecCliException.Code.CONTENT_READ_FAILED;
import static si.fri.ais.spec.api.cli.exceptions.RawSpecCliException.Code.CONTENT_UNAVAILABLE;
import static si.fri.ais.spec.api.cli.exceptions.RawSpecCliException.Code.PUBLICATION_UNAVAILABLE;

@Dependent
@CommandLine.Command(name = "get", description = "Show published text and provenance", mixinStandardHelpOptions = true)
public class RawSpecGetCliAction implements RawSpecCliAction {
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

    public RawSpecGetCliAction(RawSpecCliResolver resolver, RawSpecService rawSpecService,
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
        Spec published = rawSpecService.published(workspaceContext, spec.getId())
                .orElseThrow(() -> new RawSpecCliException(PUBLICATION_UNAVAILABLE));
        PrintWriter out = commandSpec.commandLine().getOut();
        try (Reader reader = new InputStreamReader(rawSpecService.content(workspaceContext, published.getId())
                .orElseThrow(() -> new RawSpecCliException(CONTENT_UNAVAILABLE)), StandardCharsets.UTF_8)) {
            visualization.publication(out, published);
            reader.transferTo(out);
            if (out.checkError()) {
                throw new RawSpecCliException(CONTENT_READ_FAILED);
            }
        } catch (IOException | UncheckedIOException failure) {
            throw new RawSpecCliException(CONTENT_READ_FAILED, failure);
        }
    }
}
