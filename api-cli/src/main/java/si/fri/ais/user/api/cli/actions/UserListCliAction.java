package si.fri.ais.user.api.cli.actions;

import jakarta.enterprise.context.Dependent;
import picocli.CommandLine;
import si.fri.ais.common.api.cli.CliListPrinter;
import si.fri.ais.user.api.cli.UserCliAction;
import si.fri.ais.user.core.ports.outgoing.UserService;

import java.util.List;

@Dependent
@CommandLine.Command(name = "list", description = "List users", mixinStandardHelpOptions = true)
public class UserListCliAction implements UserCliAction {

    private final UserService service;
    private final CliListPrinter listPrinter;

    @CommandLine.Spec
    CommandLine.Model.CommandSpec spec;

    public UserListCliAction(UserService service, CliListPrinter listPrinter) {
        this.service = service;
        this.listPrinter = listPrinter;
    }

    @Override
    public void run() {
        CommandLine.Help.Ansi ansi = spec.commandLine().getColorScheme().ansi();
        List<String> entries = service.list().stream()
                .map(user -> "- %s%s".formatted(user.getName(), user.isLogged() ? ansi.string(" @|green LOGGED|@") : ""))
                .toList();
        listPrinter.printList(spec.commandLine().getOut(), entries, 0);
    }
}
