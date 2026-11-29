package si.fri.ais.spec.api.cli.actions;

import jakarta.enterprise.context.Dependent;
import java.io.PrintWriter;
import picocli.CommandLine;
import si.fri.ais.spec.api.cli.SpecSourceCliAction;
import si.fri.ais.spec.api.cli.exceptions.SpecSourceCliException;
import si.fri.ais.spec.core.models.SpecSource;
import si.fri.ais.spec.core.models.SpecSourceContext;
import si.fri.ais.spec.core.models.commands.SpecSourceUpdate;
import si.fri.ais.spec.core.ports.outgoing.SpecSourceService;
import si.fri.ais.workspace.core.models.Workspace;
import si.fri.ais.workspace.core.models.WorkspaceContext;

@Dependent
@CommandLine.Command(name = "update", description = "Edit a specification source", mixinStandardHelpOptions = true)
public class SpecSourceUpdateCliAction implements SpecSourceCliAction {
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

    @CommandLine.ArgGroup
    private SubfolderEdit subfolderEdit;

    public SpecSourceUpdateCliAction(SpecSourceCliResolver resolver,
                                     SpecSourceService sources) {
        this.resolver = resolver;
        this.sources = sources;
    }

    @Override
    public void run() {
        boolean interactive = resolver.interactive(noInteractive);
        Workspace selectedWorkspace = resolver.workspace(user, workspace, interactive);
        WorkspaceContext workspaceContext = new WorkspaceContext(selectedWorkspace.getOwnerId(), selectedWorkspace.getId());
        SpecSource source = resolver.source(workspaceContext, name, interactive, SpecSourceCliResolver.Selection.ACTIVE);
        resolver.requireWritable(source, false);
        SpecSourceContext sourceContext = resolver.context(workspaceContext, source);
        String previousRoot = source.getRoot();
        SpecSourceUpdate update = edits(sourceContext, source, interactive);
        sources.update(update);
        SpecSource updated = resolver.get(sourceContext);
        out().printf("Updated source %s in workspace %s.%n", updated.getName(), selectedWorkspace.getName());
        if (!previousRoot.equals(updated.getRoot())) {
            out().printf("Previous root: %s%n", previousRoot);
        }
        out().printf("Root: %s%nSubfolder: %s%n", updated.getRoot(),
                updated.getPartition() == null ? "(unset)" : updated.getPartition());
    }

    private PrintWriter out() {
        return commandSpec.commandLine().getOut();
    }

    private SpecSourceUpdate edits(SpecSourceContext context, SpecSource source, boolean interactive) {
        if (root != null || subfolderEdit != null) {
            return SpecSourceUpdate.builder()
                    .context(context)
                    .root(resolver.validateRoot(root))
                    .subfolder(subfolderEdit == null ? null : subfolderEdit.subfolder)
                    .clearSubfolder(subfolderEdit != null && subfolderEdit.clear)
                    .build();
        }
        if (!interactive) {
            throw new SpecSourceCliException(SpecSourceCliException.Code.EDIT_REQUIRED);
        }
        String newRoot = resolver.editRoot(source.getRoot());
        if (source.getPartition() == null && SpecSourceCliResolver.LOCAL_FILES.equals(source.getType())) {
            return SpecSourceUpdate.builder().context(context).root(newRoot).build();
        }
        return resolver.editSubfolder(context, source, newRoot);
    }

    static class SubfolderEdit {
        @CommandLine.Option(names = "--subfolder", required = true, description = "Set the source subfolder")
        String subfolder;

        @CommandLine.Option(names = "--clear-subfolder", required = true, description = "Clear the source subfolder")
        boolean clear;
    }
}
