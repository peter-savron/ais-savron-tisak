package si.fri.ais.spec.api.cli.actions;

import jakarta.enterprise.context.Dependent;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.util.Arrays;
import picocli.CommandLine;
import si.fri.ais.spec.api.cli.SpecSourceCliAction;
import si.fri.ais.spec.api.cli.exceptions.SpecSourceCliException;
import si.fri.ais.spec.core.models.SpecSource;
import si.fri.ais.spec.core.ports.outgoing.SpecSourceService;
import si.fri.ais.user.api.cli.actions.UserPasswordCliResolver;
import si.fri.ais.user.core.ports.outgoing.UserAuthnService;
import si.fri.ais.workspace.core.models.Workspace;
import si.fri.ais.workspace.core.models.WorkspaceContext;

@Dependent
@CommandLine.Command(name = "delete", description = "Delete a specification source", mixinStandardHelpOptions = true)
public class SpecSourceDeleteCliAction implements SpecSourceCliAction {
    private final SpecSourceCliResolver resolver;
    private final SpecSourceService sources;
    private final UserAuthnService authentication;
    private final UserPasswordCliResolver passwords;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec commandSpec;

    @CommandLine.Option(names = {"-u", "--user"}, description = "Acting logged-in user")
    private String user;

    @CommandLine.Option(names = {"-w", "--workspace"}, description = "Workspace name")
    private String workspace;

    @CommandLine.Option(names = {"-n", "--name"}, description = "Source name")
    private String name;

    @CommandLine.Option(names = {"-p", "--password"}, description = "Acting user password (prompts if omitted)")
    private char[] password;

    public SpecSourceDeleteCliAction(SpecSourceCliResolver resolver,
                                     SpecSourceService sources,
                                     UserAuthnService authentication,
                                     UserPasswordCliResolver passwords) {
        this.resolver = resolver;
        this.sources = sources;
        this.authentication = authentication;
        this.passwords = passwords;
    }

    @Override
    public void run() {
        try {
            boolean interactive = resolver.interactive(false);
            Workspace selectedWorkspace = resolver.workspace(user, workspace, interactive);
            WorkspaceContext workspaceContext = new WorkspaceContext(selectedWorkspace.getOwnerId(), selectedWorkspace.getId());
            SpecSource source = resolver.source(workspaceContext, name, interactive, SpecSourceCliResolver.Selection.DELETABLE);
            resolver.requireWritable(source, true);
            if (password == null && !interactive) {
                throw new SpecSourceCliException(SpecSourceCliException.Code.PASSWORD_REQUIRED);
            }
            try {
                password = passwords.readPassword(password, "Password to delete source %s in workspace %s: "
                        .formatted(source.getName(), selectedWorkspace.getName()));
            } catch (IllegalArgumentException failure) {
                throw new SpecSourceCliException(SpecSourceCliException.Code.INVALID_PASSWORD, null, failure);
            }
            authentication.verifyPassword(workspaceContext.userId(), password);
            try {
                sources.delete(resolver.context(workspaceContext, source));
            } catch (UncheckedIOException failure) {
                throw new SpecSourceCliException(SpecSourceCliException.Code.CLEANUP_FAILED, source.getName(), failure);
            }
            out().printf("Deleted source %s from workspace %s.%n", source.getName(), selectedWorkspace.getName());
        } finally {
            if (password != null) {
                Arrays.fill(password, '\0');
                password = null;
            }
        }
    }

    private PrintWriter out() {
        return commandSpec.commandLine().getOut();
    }
}
