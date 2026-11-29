package si.fri.ais.spec.api.cli.actions;

import jakarta.enterprise.context.Dependent;
import picocli.CommandLine;
import si.fri.ais.common.core.prompts.SelectionPrompt;
import si.fri.ais.spec.api.cli.SpecSourceCliAction;
import si.fri.ais.spec.api.cli.exceptions.SpecSourceCliException;
import si.fri.ais.spec.core.ports.outgoing.SpecSourceService;

import java.util.List;
import java.util.function.Function;

@Dependent
@CommandLine.Command(name = "describe-provider", description = "Show a source provider's configuration", mixinStandardHelpOptions = true)
public class SpecSourceDescribeProviderCliAction implements SpecSourceCliAction {
    private final SpecSourceService sources;
    private final SpecSourceCliResolver resolver;
    private final SelectionPrompt selection;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec commandSpec;

    @CommandLine.Option(names = "--type", description = "Provider type from list-providers")
    private String type;

    @CommandLine.Option(names = {"-I", "--no-interactive"}, description = "Disable interactive prompts")
    private boolean noInteractive;

    public SpecSourceDescribeProviderCliAction(SpecSourceService sources, SpecSourceCliResolver resolver,
                                              SelectionPrompt selection) {
        this.sources = sources;
        this.resolver = resolver;
        this.selection = selection;
    }

    @Override
    public void run() {
        String providerType = resolveType();
        commandSpec.commandLine().getOut().println(sources.describeConfiguration(providerType));
    }

    private String resolveType() {
        if (type != null && !type.isBlank()) {
            return type;
        }
        if (type != null || !resolver.interactive(noInteractive)) {
            throw new SpecSourceCliException(SpecSourceCliException.Code.PROVIDER_TYPE_REQUIRED);
        }
        List<String> providerTypes = sources.availableTypes();
        if (providerTypes.isEmpty()) {
            throw new SpecSourceCliException(SpecSourceCliException.Code.NO_PROVIDERS);
        }
        return selection.select("Select a source provider type:", providerTypes, Function.identity());
    }
}
