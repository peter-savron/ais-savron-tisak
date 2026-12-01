package si.fri.ais.spec.core.ports.outgoing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import si.fri.ais.common.core.utils.files.ResettableFile;
import si.fri.ais.spec.core.exceptions.SpecSourceException;
import si.fri.ais.spec.core.exceptions.SpecSourceReadException;
import si.fri.ais.spec.core.exceptions.SpecSourceValidationException;
import si.fri.ais.spec.core.models.SpecSource;
import si.fri.ais.spec.core.models.SpecSyncEvent;

/**
 * Interprets a source configuration, discovers upstream items and reads their content. Register
 * each implementation as a CDI bean with an explicit {@code @Named} value equal to its stable,
 * case-sensitive source type identifier.
 *
 * <p>Core authorizes access before discovery and reads. The provider accesses the upstream source
 * without modifying it. Core assigns item UUIDs, reconciles observations and publishes converted
 * content through the persistence ports.
 */
public interface SpecProvider {
  /**
   * Describes the provider's root and subfolder syntax, selection rules and configuration example.
   *
   * @return a nonempty Markdown guide available without a configured source or upstream connection
   */
  String describeConfiguration();

  /**
   * Validates the source root, optional subfolder and selection rules for this provider.
   *
   * @param source proposed source configuration
   * @throws SpecSourceValidationException with the field path and reason for each detected
   *     violation
   */
  void validate(@NotNull SpecSource source);

  /**
   * Returns one batch of changes for the current selection. Repeating the last successful input
   * replays the same batch. Advance using the continuation cursor when another batch follows, or
   * the returned batch cursor after the final batch. Report deletions only on confirmed removal
   * from the selection.
   *
   * @param source authorized source configuration
   * @param cursor last accepted input for replay, the issued cursor for advancement, or null
   *     for initial discovery
   * @return a batch for the supplied source, with an empty final batch when there are no changes
   * @throws SpecSourceException with code DISCOVERY_FAILED when discovery cannot be completed
   */
  @NotNull
  @Valid
  SpecSyncEvent discover(@NotNull SpecSource source, String cursor);

  /**
   * Opens a stable handle to the latest available item. The discovery cursor is advisory and
   * repeated reads may return different versions. Core treats absence or a retrieval failure
   * as unavailable.
   *
   * @param source authorized source configuration
   * @param externalId source-scoped key used to retrieve the file
   * @param cursor optional discovery context
   * @return a result the caller must close after use, or null when the item is absent
   * @throws SpecSourceReadException if retrieval fails, with the reason code and underlying cause
   *     when available
   */
  ResettableFile read(SpecSource source, String externalId, String cursor)
      throws SpecSourceReadException;
}
