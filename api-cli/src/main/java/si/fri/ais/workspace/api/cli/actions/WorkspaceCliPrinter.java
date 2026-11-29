package si.fri.ais.workspace.api.cli.actions;

import jakarta.enterprise.context.ApplicationScoped;
import org.jline.terminal.Terminal;
import si.fri.ais.common.api.cli.CliListPrinter;
import si.fri.ais.workspace.core.models.Workspace;

import java.util.List;

@ApplicationScoped
public class WorkspaceCliPrinter {
    private final Terminal terminal;
    private final CliListPrinter listPrinter;

    public WorkspaceCliPrinter(Terminal terminal, CliListPrinter listPrinter) {
        this.terminal = terminal;
        this.listPrinter = listPrinter;
    }

    void print(Workspace workspace) {
        var out = terminal.writer();
        out.printf("name: %s%n", workspace.getName());
        if (workspace.getTitle() != null) {
            out.printf("title: %s%n", workspace.getTitle());
        }
        if (workspace.getDescription() != null) {
            out.printf("description:%n%s%n", workspace.getDescription());
        }
        terminal.flush();
    }

    void printList(List<Workspace> workspaces) {
        if (workspaces.isEmpty()) {
            terminal.writer().println("You have no workspaces.");
        }
        listPrinter.printList(terminal.writer(), workspaces.stream().map(Workspace::getName).toList(), 0);
    }
}
