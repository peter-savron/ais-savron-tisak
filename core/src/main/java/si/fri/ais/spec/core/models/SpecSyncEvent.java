package si.fri.ais.spec.core.models;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.Builder;

/**
 * A batch of upstream item changes from a source discovery scan.
 *
 * @param specSourceId the source being scanned
 * @param cursor the opaque batch token, used to advance after a final batch
 * @param hasNext whether another batch follows
 * @param nextCursor the continuation token when another batch follows
 * @param changes the upstream changes in this batch
 */
@Builder
public record SpecSyncEvent(
    @NotNull UUID specSourceId,
    @NotNull String cursor,
    @NotNull Boolean hasNext,
    String nextCursor,
    @NotNull List<@NotNull @Valid Change> changes) {

  public SpecSyncEvent {
    changes = List.copyOf(changes);
  }

  @AssertTrue(message = "If there is another spec Event, a cursor to it should be provided.")
  public boolean hasNextCursorCorrectlySet() {
    return hasNext == (nextCursor != null);
  }

  /**
   * An upstream item change reported during sync.
   *
   * @param event the upstream change, reported as NEW, UPDATED, MOVED or DELETED
   * @param externalId the source-scoped item key, such as {@code api/orders.md}. Required for
   *     events other than MOVED.
   * @param externalHash the upstream content hash, when available
   * @param movedFrom the previous source-scoped item key; required for MOVED
   * @param movedTo the current source-scoped item key; required for MOVED
   * @param updatedAt the upstream modification time, when available
   */
  @Builder
  public record Change(
      @NotNull SpecProcessingEvent event,
      String externalId,
      String externalHash,
      String movedFrom,
      String movedTo,
      Instant updatedAt) {
    @AssertTrue(message = "MOVED requires both movedFrom and movedTo")
    public boolean isMoveEndpointsPresent() {
      if (event != SpecProcessingEvent.MOVED) {
        return true;
      }

      return (movedFrom != null && movedTo != null);
    }

    @AssertTrue(message = "Events other than MOVED require externalId")
    public boolean isExternalIdPresentWhenRequired() {
      if (event == SpecProcessingEvent.MOVED) {
        return true;
      }

      return externalId != null;
    }
  }
}
