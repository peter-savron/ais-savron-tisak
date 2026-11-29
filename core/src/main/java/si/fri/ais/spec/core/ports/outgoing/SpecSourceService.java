package si.fri.ais.spec.core.ports.outgoing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import si.fri.ais.spec.core.models.*;
import si.fri.ais.spec.core.models.commands.*;
import si.fri.ais.spec.core.models.SpecSyncResult;
import si.fri.ais.workspace.core.models.WorkspaceContext;
import java.util.*;

/**
 * Manages workspace-scoped source registrations and synchronization.
 * Required workspace and user lookups report WORKSPACE_UNAVAILABLE or USER_UNAVAILABLE.
 * Mutations report SOURCE_UNAVAILABLE for an inaccessible source and SOURCE_BUSY for a conflicting claim.
 * Configuration failures expose field violations. Duplicate registrations report NAME_CONFLICT.
 * @see si.fri.ais.spec.core.exceptions.SpecSourceException
 */
public interface SpecSourceService {

    List<String> availableTypes();
    String describeConfiguration(@NotBlank String type);

    SpecSource create(@Valid @NotNull WorkspaceContext context, @Valid @NotNull SpecSourceCreate input);
    Optional<SpecSource> get(@Valid @NotNull SpecSourceContext context);
    List<SpecSource> list(@Valid @NotNull WorkspaceContext context);
    void update(@Valid @NotNull SpecSourceUpdate input);
    void delete(@Valid @NotNull SpecSourceContext context);

    /**
     * Returns one result per attempted discovery batch in order. Stops after a failed or
     * partially failed batch. A discovery error adds a failure result with no changes.
     *
     * @throws si.fri.ais.spec.core.exceptions.SpecSourceException with code UNCOMMITTED_WORK
     *     if pending or failed staged items must be resolved before starting discovery
     */
    List<SpecSyncResult> sync(@Valid @NotNull SpecSourceContext context);

    /**
     * Retry unprocessable items for the selected source without discovery.
     * Returns the attempted items and their outcomes. Uses the same source claim as sync.
     *
     * @throws si.fri.ais.spec.core.exceptions.SpecSourceException if the source or workspace is
     *     unavailable or the source is busy
     */
    SpecSyncResult handleUnprocessed(@Valid @NotNull SpecSourceContext context);

    /**
     * Retry failed items from the source's uncommitted sync changes without discovery.
     * Commit the staged snapshot once all outstanding items are resolved.
     */
    SpecSyncResult recoverFailures(@Valid @NotNull SpecSourceContext context);

    List<Spec> items(@Valid @NotNull SpecSourceContext context);
}
