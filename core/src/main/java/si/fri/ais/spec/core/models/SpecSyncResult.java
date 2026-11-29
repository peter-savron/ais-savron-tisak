package si.fri.ais.spec.core.models;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;

/**
 * Source identity and the outcomes recorded by one synchronization.
 *
 * @param specSourceId ID of the synchronized source
 * @param specSourceName name of the synchronized source
 * @param specSourceRoot configured root of the synchronized source
 * @param status aggregate synchronization outcome
 * @param changes item events and their processing outcomes
 */
@Builder
public record SpecSyncResult(
    @NotNull UUID specSourceId,
    @NotNull String specSourceName,
    @NotNull String specSourceRoot,
    @NotNull Outcome status,
    @NotNull List<@NotNull @Valid Change> changes) {

  public SpecSyncResult {
    changes = List.copyOf(changes);
  }

  @Getter
  public enum Outcome {
    FAILURE(false),
    PARTIAL_FAILURE(false),
    SUCCESS_UNRESOLVED(true),
    SUCCESS(true);

    private final boolean success;

    Outcome(boolean success) {
      this.success = success;
    }
  }

  @Builder
  public record Change(
      @NotNull SpecProcessingEvent event,
      @NotNull Outcome outcome,
      @NotNull UUID specId,
      @NotNull String filename,
      @NotNull String locator) {
    public enum Outcome {
      SUCCESS,
      ERROR,
      UNPROCESSABLE;
    }
  }
}
