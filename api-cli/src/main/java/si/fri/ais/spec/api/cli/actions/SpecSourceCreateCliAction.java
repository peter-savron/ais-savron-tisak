package si.fri.ais.spec.api.cli.actions;

import jakarta.enterprise.context.Dependent;
import java.io.PrintWriter;
import picocli.CommandLine;
import si.fri.ais.spec.api.cli.SpecSourceCliAction;
import si.fri.ais.spec.core.exceptions.SpecSourceException;
import si.fri.ais.spec.core.models.SpecSource;
import si.fri.ais.spec.core.models.commands.SpecSourceCreate;
import si.fri.ais.spec.core.ports.outgoing.SpecSourceService;
import si.fri.ais.workspace.core.models.Workspace;
import si.fri.ais.workspace.core.models.WorkspaceContext;

@Dependent
@CommandLine.Command(name = "create", description = "Register a specification source", mixinStandardHelpOptions = true)
public class SpecSourceCreateCliAction implements SpecSourceCliAction {
    private final SpecSourceCliResolver resolver;
    private final SpecSourceService sources;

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

    @CommandLine.Option(names = {"--root"}, description = "Source root")
    private String root;

    @CommandLine.Option(names = {"--type"}, description = "Source type (default LOCAL_FILES)")
    private String type;

    @CommandLine.Option(names = {"--subfolder"}, description = "Provider-specific subfolder")
    private String subfolder;

    public SpecSourceCreateCliAction(SpecSourceCliResolver resolver,
                                     SpecSourceService sources) {
        this.resolver = resolver;
        this.sources = sources;
    }

    @Override
    public void run() {
        boolean interactive = resolver.interactive(noInteractive);
        Workspace selectedWorkspace = resolver.workspace(user, workspace, interactive);
        WorkspaceContext workspaceContext = new WorkspaceContext(selectedWorkspace.getOwnerId(), selectedWorkspace.getId());
        String sourceName = resolver.createName(name, interactive);
        String sourceType = type == null ? SpecSourceCliResolver.LOCAL_FILES : type;
        if (!sources.availableTypes().contains(sourceType)) {
            throw new SpecSourceException(SpecSourceException.Code.UNSUPPORTED_SOURCE_TYPE, "Unknown provider");
        }
        if (interactive && (root == null || subfolder == null && !SpecSourceCliResolver.LOCAL_FILES.equals(sourceType))) {
            out().println(sources.describeConfiguration(sourceType));
            out().flush();
        }
        SpecSource source = sources.create(workspaceContext, SpecSourceCreate.builder()
                .name(sourceName)
                .type(sourceType)
                .root(resolver.createRoot(root, interactive))
                .subfolder(interactive && subfolder == null && !SpecSourceCliResolver.LOCAL_FILES.equals(sourceType)
                        ? resolver.optionalSubfolder() : subfolder)
                .build());
        out().printf("Created source %s in workspace %s with root %s.%n",
                source.getName(), selectedWorkspace.getName(), source.getRoot());
    }

    private PrintWriter out() {
        return commandSpec.commandLine().getOut();
    }
}
