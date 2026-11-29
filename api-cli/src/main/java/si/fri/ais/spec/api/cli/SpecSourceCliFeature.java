package si.fri.ais.spec.api.cli;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import picocli.CommandLine;
import si.fri.ais.common.api.cli.CliFeature;

@Dependent
@CommandLine.Command(
        name = "spec-source",
        description = "Manage specification sources.",
        mixinStandardHelpOptions = true,
        modelTransformer = SpecSourceCliFeature.SpecSourceActionsRegistration.class
)
public class SpecSourceCliFeature implements CliFeature {
    @CommandLine.Spec
    CommandLine.Model.CommandSpec commandSpec;

    @Override
    public void run() {
        commandSpec.commandLine().usage(System.out);
    }

    @ApplicationScoped
    public static class SpecSourceActionsRegistration implements CommandLine.IModelTransformer {
        private final Instance<SpecSourceCliAction> actions;

        public SpecSourceActionsRegistration(Instance<SpecSourceCliAction> actions) {
            this.actions = actions;
        }

        @Override
        public CommandLine.Model.CommandSpec transform(CommandLine.Model.CommandSpec spec) {
            actions.forEach(spec.commandLine()::addSubcommand);
            return spec;
        }
    }
}
