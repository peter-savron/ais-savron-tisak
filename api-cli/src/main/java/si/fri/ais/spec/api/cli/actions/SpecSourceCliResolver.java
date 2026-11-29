package si.fri.ais.spec.api.cli.actions;

import jakarta.enterprise.context.ApplicationScoped;
import org.jline.reader.LineReader;
import org.jline.terminal.Terminal;
import si.fri.ais.common.api.cli.prompts.LinePrompt;
import si.fri.ais.common.core.models.NamedObject;
import si.fri.ais.common.core.prompts.SelectionPrompt;
import si.fri.ais.session.api.cli.actions.SessionCliResolver;
import si.fri.ais.session.api.cli.exceptions.SessionCliException;
import si.fri.ais.session.core.models.ResolvedSession;
import si.fri.ais.session.core.models.Session;
import si.fri.ais.session.core.models.SessionSlot;
import si.fri.ais.session.core.models.commands.SessionResolve;
import si.fri.ais.session.core.ports.outgoing.SessionService;
import si.fri.ais.spec.api.cli.exceptions.SpecSourceCliException;
import si.fri.ais.spec.core.models.SpecSource;
import si.fri.ais.spec.core.models.SpecSourceContext;
import si.fri.ais.spec.core.models.commands.SpecSourceUpdate;
import si.fri.ais.spec.core.ports.outgoing.SpecSourceService;
import si.fri.ais.user.core.models.User;
import si.fri.ais.user.core.ports.outgoing.UserService;
import si.fri.ais.workspace.core.models.Workspace;
import si.fri.ais.workspace.core.models.WorkspaceContext;
import si.fri.ais.workspace.core.ports.outgoing.WorkspaceService;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import static si.fri.ais.spec.api.cli.exceptions.SpecSourceCliException.Code.*;
import static si.fri.ais.workspace.api.cli.exceptions.WorkspaceCliExceptionMapper.NAME_RULES;

@ApplicationScoped
public class SpecSourceCliResolver {
    static final String LOCAL_FILES = "LOCAL_FILES";
    private static final Pattern NAME = Pattern.compile(NamedObject.NAME_FORMAT);

    private final LineReader reader;
    private final SelectionPrompt selection;
    private final SessionCliResolver sessionSlots;
    private final SessionService sessions;
    private final UserService users;
    private final WorkspaceService workspaces;
    private final SpecSourceService sources;

    public SpecSourceCliResolver(LineReader reader, SelectionPrompt selection, SessionCliResolver sessionSlots,
                                 SessionService sessions, UserService users, WorkspaceService workspaces,
                                 SpecSourceService sources) {
        this.reader = reader;
        this.selection = selection;
        this.sessionSlots = sessionSlots;
        this.sessions = sessions;
        this.users = users;
        this.workspaces = workspaces;
        this.sources = sources;
    }

    boolean interactive(boolean disabled) {
        String terminalType = reader.getTerminal().getType();
        return !disabled && !Terminal.TYPE_DUMB.equals(terminalType) && !Terminal.TYPE_DUMB_COLOR.equals(terminalType);
    }

    Workspace workspace(String user, String workspace, boolean interactive) {
        UUID explicitUserId = user == null ? null : loggedInUser(user);
        Optional<Session> defaults = user == null || workspace == null ? defaults() : Optional.empty();
        UUID userId = explicitUserId != null ? explicitUserId : defaults.map(Session::getUserId)
                .orElseThrow(() -> new SessionCliException(
                        SessionCliException.Code.SESSION_INACTIVE, SessionSlot.GLOBAL_ID));

        if (workspace != null) {
            validateName(workspace, "workspace name");
            return workspaces.getWorkspace(userId, workspace)
                    .orElseThrow(() -> new SpecSourceCliException(WORKSPACE_UNAVAILABLE));
        }
        Optional<UUID> workspaceId = defaults.map(Session::getWorkspaceId);
        if (workspaceId.isPresent()) {
            return workspaces.getWorkspace(new WorkspaceContext(userId, workspaceId.get()))
                    .orElseThrow(() -> new SpecSourceCliException(WORKSPACE_UNAVAILABLE));
        }
        if (!interactive) {
            throw new SpecSourceCliException(WORKSPACE_REQUIRED);
        }
        List<Workspace> candidates = workspaces.list(userId);
        if (candidates.isEmpty()) {
            throw new SpecSourceCliException(NO_WORKSPACES);
        }
        return selection.select("Select a workspace for specification sources:", candidates, Workspace::getName);
    }

    private Optional<Session> defaults() {
        return sessions.resolveDefaults(SessionResolve.builder().slot(sessionSlots.slot(false, null)).build())
                .or(() -> sessions.resolveDefaults(SessionResolve.builder().slot(sessionSlots.slot(true, null)).build()))
                .map(ResolvedSession::getEffectiveSession);
    }

    private UUID loggedInUser(String name) {
        validateName(name, "user name");
        User user = users.getUser(name).orElseThrow(() -> new SpecSourceCliException(USER_UNAVAILABLE, name));
        if (!user.isLogged()) {
            throw new SpecSourceCliException(LOGIN_REQUIRED, name);
        }
        return user.getId();
    }

    SpecSource source(WorkspaceContext context, String name, boolean interactive, Selection scope) {
        if (name != null) {
            validateName(name, "source name");
            return sources.list(context).stream()
                    .filter(source -> source.getName().equals(name))
                    .findFirst()
                    .orElseThrow(() -> new SpecSourceCliException(SOURCE_UNAVAILABLE));
        }
        if (!interactive) {
            throw new SpecSourceCliException(NAME_REQUIRED);
        }
        List<SpecSource> candidates = sources.list(context).stream()
                .filter(source -> scope.includes(source.getStatus()))
                .sorted(Comparator.comparing(SpecSource::getName))
                .toList();
        if (candidates.isEmpty()) {
            throw new SpecSourceCliException(scope.empty);
        }
        return selection.select("Select a specification source:", candidates, SpecSource::getName);
    }

    void requireWritable(SpecSource source, boolean deleting) {
        if (source.getStatus() == SpecSource.Status.SYNCING) {
            throw new SpecSourceCliException(SYNC_IN_PROGRESS);
        }
        if (!deleting && source.getStatus() == SpecSource.Status.MARKED_FOR_DELETION) {
            throw new SpecSourceCliException(MARKED_FOR_DELETION);
        }
    }

    SpecSourceContext context(WorkspaceContext workspace, SpecSource source) {
        return new SpecSourceContext(workspace.userId(), workspace.workspaceId(), source.getId());
    }

    SpecSource get(SpecSourceContext context) {
        return sources.get(context).orElseThrow(() -> new SpecSourceCliException(SOURCE_UNAVAILABLE));
    }

    String createName(String name, boolean interactive) {
        if (name != null) {
            validateName(name, "source name");
            return name;
        }
        if (!interactive) {
            throw new SpecSourceCliException(NAME_REQUIRED);
        }
        while (true) {
            String input = LinePrompt.read(reader, "Source name: ");
            if (NAME.matcher(input).matches()) {
                return input;
            }
            reader.printAbove(NAME_RULES);
        }
    }

    private void validateName(String name, String field) {
        if (!NAME.matcher(name).matches()) {
            throw new SpecSourceCliException(INVALID_NAME, field);
        }
    }

    String validateRoot(String root) {
        if (root != null && root.isBlank()) {
            throw new SpecSourceCliException(ROOT_REQUIRED);
        }
        return root;
    }

    String createRoot(String root, boolean interactive) {
        if (root != null) {
            return validateRoot(root);
        }
        if (!interactive) {
            throw new SpecSourceCliException(ROOT_REQUIRED);
        }
        return promptRoot("Source root: ", false);
    }

    String editRoot(String currentRoot) {
        return promptRoot("Source root (" + currentRoot + ", Enter to keep): ", true);
    }

    private String promptRoot(String message, boolean keepCurrent) {
        while (true) {
            String input = LinePrompt.read(reader, message);
            if (keepCurrent && input.isEmpty()) {
                return null;
            }
            if (!input.isBlank()) {
                return input;
            }
            reader.printAbove("Enter a source root.");
        }
    }

    String optionalSubfolder() {
        String input = LinePrompt.read(reader, "Subfolder (Enter to skip): ");
        return input.isEmpty() ? null : input;
    }

    SpecSourceUpdate editSubfolder(SpecSourceContext context, SpecSource source, String root) {
        reader.printAbove("Current subfolder: " + (source.getPartition() == null ? "(unset)" : source.getPartition()));
        SubfolderChoice choice = selection.select("Choose how to update the source subfolder:",
                List.of(SubfolderChoice.values()), SubfolderChoice::label);
        return SpecSourceUpdate.builder()
                .context(context)
                .root(root)
                .subfolder(choice == SubfolderChoice.SET ? LinePrompt.read(reader, "Subfolder: ") : null)
                .clearSubfolder(choice == SubfolderChoice.CLEAR)
                .build();
    }

    enum Selection {
        ALL(NO_SOURCES),
        ACTIVE(NO_ACTIVE_SOURCES),
        DELETABLE(NO_DELETABLE_SOURCES);

        private final SpecSourceCliException.Code empty;

        Selection(SpecSourceCliException.Code empty) {
            this.empty = empty;
        }

        boolean includes(SpecSource.Status status) {
            return switch (this) {
                case ALL -> true;
                case ACTIVE -> status == SpecSource.Status.ACTIVE;
                case DELETABLE -> status != SpecSource.Status.SYNCING;
            };
        }
    }

    private enum SubfolderChoice {
        KEEP("Keep the current subfolder"),
        SET("Set a subfolder"),
        CLEAR("Clear the subfolder");

        private final String label;

        SubfolderChoice(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }
}
