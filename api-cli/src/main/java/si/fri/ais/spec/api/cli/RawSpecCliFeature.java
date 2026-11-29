package si.fri.ais.spec.api.cli;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Instance;
import picocli.CommandLine;
import si.fri.ais.common.api.cli.CliFeature;

@Dependent
@CommandLine.Command(
        name = "spec-raw",
        description = "Read published specifications and their revisions.",
        mixinStandardHelpOptions = true,
        modelTransformer = RawSpecCliFeature.RawSpecActionsRegistration.class
)
public class RawSpecCliFeature implements CliFeature {
    @CommandLine.Spec
    CommandLine.Model.CommandSpec commandSpec;

    @Override
    public void run() {
        commandSpec.commandLine().usage(System.out);
    }

    @ApplicationScoped
    public static class RawSpecActionsRegistration implements CommandLine.IModelTransformer {
        private final Instance<RawSpecCliAction> actions;

        public RawSpecActionsRegistration(Instance<RawSpecCliAction> actions) {
            this.actions = actions;
        }

        @Override
        public CommandLine.Model.CommandSpec transform(CommandLine.Model.CommandSpec spec) {
            actions.forEach(spec.commandLine()::addSubcommand);
            return spec;
        }
    }
}
