package si.fri.ais.spec.core.models;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

/** Stable identity and lifecycle of an upstream item and its optional normalized publication. */
@Getter
@SuperBuilder
@Setter
public class Spec {
  /** Stable UUID assigned by core when the item is first recorded. */
  private UUID id;

  /** Owning source, which scopes the remote lookup key. */
  @NotNull private UUID sourceId;

  /** Latest upstream observation and fetched input metadata. */
  @NotNull @Valid private Remote remote;

  /** Last successfully normalized publication, absent until first publication. */
  @Valid private Processed processed;

  /** Most recent change handled by synchronization or explicit retry. */
  @NotNull private SpecProcessingEvent lastProcessingEvent;

  /** State of the most recent processing attempt. */
  @NotNull private ProcessingStatus lastProcessingStatus;

  /** Opaque source snapshot revision recorded on commit. Null while the item is staged. */
  private String revision;

  /** ID of the most recent reverse metadata diff, absent before history exists. */
  private UUID lastDiffId;

  /** True when the repository read this snapshot while the source was syncing. */
  private boolean potentiallyStale;

  /** Whether committed change was queued to be processed to be embedded. */
  @Builder.Default private Boolean vectorProcessingQueued = false;

  /** Whether ordinary application queries should hide this item's publication. */
  @Builder.Default private Boolean vectorProcessingDone = false;

  /** Whether ordinary application queries should hide this item's publication. */
  @Builder.Default private Boolean ignored = false;

  /** Whether the publication has been retired from ordinary reads. */
  @Builder.Default private Boolean deleted = false;

  /** Whether this snapshot is ignored. */
  public boolean isIgnored() {
    return Boolean.TRUE.equals(ignored);
  }

  /** Whether this snapshot is retired. */
  public boolean isDeleted() {
    return Boolean.TRUE.equals(deleted);
  }

  public enum ProcessingStatus {
    PENDING,
    DONE,
    FAILED,
    UNPROCESSABLE
  }

  /** Provider metadata and provenance of the fetched input. */
  @Getter
  @Setter
  @Builder
  public static class Remote {
    /** Source-scoped lookup key, such as `api/orders.md` for a local file. */
    @NotBlank private String externalId;

    /** Hash reported by the provider at discovery, when available. */
    private String externalHash;

    /** Display filename reported by the provider, when available. */
    private String fileName;

    /** Upstream address, such as a URL or file path. */
    private String location;

    /** Upstream modification time, when available. */
    private Instant updatedAt;

    /** Hash computed from the exact bytes retrieved. */
    private String contentHash;

    /** Upstream input format, when available. */
    private String inputFormat;

    /** Short description of the upstream item. */
    private String metadata;
  }

  /** Metadata of the last successful normalized publication. */
  @Getter
  @Setter
  @Builder
  public static class Processed {
    /** Hash of the normalized output bytes. */
    private String contentHash;

    /** Managed filename recorded on publication. Null for a staged replacement. */
    private String fileName;

    /** Managed location recorded by storage. */
    private String location;

    /** MIME type of the normalized output. */
    private String format;
  }
}
