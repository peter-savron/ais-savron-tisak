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
   * Returns one batch of changes for the current selection. Successive batches must describe the
   * same discovery scan. When another batch follows, set {@code hasNext} and return a continuation
   * cursor that has not been used in this scan. Report deletions only when the scan confirms
   * absence.
   *
   * @param source authorized source configuration
   * @param cursor the opaque cursor returned by the previous batch, or null to start a scan
   * @return a batch for the supplied source, with an empty final batch when there are no changes
   * @throws SpecSourceException with code DISCOVERY_FAILED when discovery cannot be completed
   */
  @NotNull
  @Valid
  SpecSyncEvent discover(@NotNull SpecSource source, String cursor);

  /**
   * Reads the item using the cursor supplied to discovery. A null cursor allows a read without a
   * cursor check, including when retrying an item without discovery. Return null when the item is
   * absent or throw a reason-coded exception for retrieval failures. Core treats either as
   * unavailable.
   *
   * @param source authorized source configuration
   * @param externalId source-scoped key used to retrieve the file
   * @param cursor the discovery input cursor, or null for an unconditional read
   * @return a result the caller must close after use, or null when the item is absent
   * @throws SpecSourceReadException if retrieval fails, with the reason code and underlying cause
   *     when available
   */
  ResettableFile read(SpecSource source, String externalId, String cursor)
      throws SpecSourceReadException;
}
