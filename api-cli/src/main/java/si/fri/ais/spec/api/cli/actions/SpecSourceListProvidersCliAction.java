package si.fri.ais.spec.api.cli.actions;

import jakarta.enterprise.context.Dependent;
import picocli.CommandLine;
import si.fri.ais.common.api.cli.CliListPrinter;
import si.fri.ais.spec.api.cli.SpecSourceCliAction;
import si.fri.ais.spec.core.ports.outgoing.SpecSourceService;

import java.io.PrintWriter;

@Dependent
@CommandLine.Command(name = "list-providers", description = "List available source providers", mixinStandardHelpOptions = true)
public class SpecSourceListProvidersCliAction implements SpecSourceCliAction {
    private final SpecSourceService sources;
    private final CliListPrinter listPrinter;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec commandSpec;

    public SpecSourceListProvidersCliAction(SpecSourceService sources, CliListPrinter listPrinter) {
        this.sources = sources;
        this.listPrinter = listPrinter;
    }

    @Override
    public void run() {
        PrintWriter out = commandSpec.commandLine().getOut();
        listPrinter.printList(out, sources.availableTypes(), 0);
    }
}
