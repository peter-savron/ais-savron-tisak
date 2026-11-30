package si.fri.ais.session.api.cli.actions;

import jakarta.enterprise.context.Dependent;
import picocli.CommandLine;
import si.fri.ais.session.api.cli.SessionCliAction;
import si.fri.ais.session.api.cli.exceptions.SessionCliException;
import si.fri.ais.session.core.models.SessionSlot;
import si.fri.ais.session.core.models.commands.SessionGet;
import si.fri.ais.session.core.models.commands.SessionSet;
import si.fri.ais.session.core.ports.outgoing.SessionService;

@Dependent
@CommandLine.Command(name = "set", description = "Update the preferences of an active session", mixinStandardHelpOptions = true)
public class SessionSetCliAction implements SessionCliAction {
    private final SessionService sessions;
    private final SessionCliResolver resolver;

    @CommandLine.Spec
    CommandLine.Model.CommandSpec spec;

    @CommandLine.ArgGroup
    Selector selector;

    @CommandLine.Option(names = {"-u", "--user"}, description = "User name")
    String user;

    @CommandLine.Option(names = {"-w", "--workspace"}, description = "Workspace name")
    String workspace;

    public SessionSetCliAction(SessionService sessions, SessionCliResolver resolver) {
        this.sessions = sessions;
        this.resolver = resolver;
    }

    @Override
    public void run() {
        var slot = targetSlot();
        var userId = user == null && workspace != null ? null : resolver.userId(user, true);
        var workspaceName = workspace == null && user == null ? resolver.promptWorkspaceName() : workspace;
        sessions.set(SessionSet.builder().slot(slot).userId(userId)
                .workspaceId(resolver.workspaceId(workspaceName, userId, slot)).build());
        spec.commandLine().getOut().printf("Updated %s.%n", SessionCliPrinter.label(slot));
    }

    private SessionSlot targetSlot() {
        if (selector != null) {
            return resolver.slot(selector.global, selector.name);
        }
        return sessions.get(SessionGet.builder().slot(resolver.slot(false, null)).build())
                .orElseThrow(() -> new SessionCliException(SessionCliException.Code.SESSION_INACTIVE))
                .getEffectiveSession().getSlot();
    }

    static class Selector {
        @CommandLine.Option(names = {"-l", "--local"}, required = true, description = "Select the terminal's own session")
        boolean local;

        @CommandLine.Option(names = {"-g", "--global"}, required = true, description = "Select the global session")
        boolean global;

        @CommandLine.Option(names = {"-n", "--name"}, required = true, description = "Select a named session")
        String name;
    }
}
