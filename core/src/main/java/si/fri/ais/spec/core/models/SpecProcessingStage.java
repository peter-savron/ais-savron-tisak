package si.fri.ais.spec.core.models;

import lombok.experimental.SuperBuilder;

/** Complete editable candidate for one Spec. Its revision is assigned only at commit. */
@SuperBuilder
public class SpecProcessingStage extends Spec {}
