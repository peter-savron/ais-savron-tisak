package si.fri.ais.spec.core.models;

import lombok.experimental.SuperBuilder;

/**
 * Reverse metadata for a commit. Simple fields are omitted when unchanged. Remote and processed
 * are present when they existed before the commit; their simple fields are omitted when unchanged.
 * A null composite means it was absent before the commit.
 * The inherited lastDiffId links the preceding entry.
 */
@SuperBuilder
public class SpecDiff extends Spec {
    // TODO add SpecContentDiff
}
