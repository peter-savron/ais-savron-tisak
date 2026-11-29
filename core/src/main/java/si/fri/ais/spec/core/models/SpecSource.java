package si.fri.ais.spec.core.models;

import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import si.fri.ais.common.core.models.NamedObject;

/** A named upstream selection owned by one workspace. */
@Getter
@SuperBuilder
@Setter
public class SpecSource {
  public enum Status {
    ACTIVE,
    SYNCING,
    MARKED_FOR_DELETION
  }

  public boolean isPotentiallyStale() {
    return status == Status.SYNCING;
  }

  @NotNull private UUID id;
  @NotNull private UUID workspaceId;

  @NotNull
  @Pattern(regexp = NamedObject.NAME_FORMAT)
  private String name;

  /** Continuation cursor persisted after the most recently processed discovery batch. */
  private String lastSyncCursor;

  @NotNull private Status status;

  @NotBlank private String type;
  @NotBlank private String root;
  private String partition;

  @NotNull private List<@NotBlank String> selectionRules;
}
