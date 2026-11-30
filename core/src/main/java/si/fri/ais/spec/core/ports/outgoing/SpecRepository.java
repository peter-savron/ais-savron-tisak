package si.fri.ais.spec.core.ports.outgoing;

import java.io.InputStream;
import java.util.*;
import si.fri.ais.spec.core.exceptions.SpecSourceException;
import si.fri.ais.spec.core.models.*;

/**
 * Ordinary reads return detached committed snapshots. Populate potentiallyStale on returned models
 * from the source status read in the same snapshot. The flag describes the read and is not
 * persisted.
 */
public interface SpecRepository {
  /** Find an item by its stable ID, including unpublished and soft-deleted items. */
  Optional<Spec> get(UUID rawId);

  /** Return the persisted stage, if one exists. This read never creates a stage. */
  Optional<SpecProcessingStage> getStage(UUID rawId);

  /** Return all persisted stages for a source, regardless of processing status. */
  List<SpecProcessingStage> getStaged(UUID sourceId);

  /**
   * Open normalized UTF-8 content. The caller closes the stream; ignored Specs are omitted unless
   * requested for sync.
   */
  Optional<InputStream> content(UUID rawId, boolean includeIgnored);

  /**
   * Upsert stage metadata and normalized content atomically while its source is SYNCING. Make the
   * content visible to ordinary reads on snapshot commit. Consume the stream before returning. The
   * caller owns and closes it.
   */
  void stage(SpecProcessingStage stage, InputStream content);

  /**
   * Commit pending publication changes as a snapshot in the source repository. The source must
   * still be held by the active sync. Reject the commit if any staged item is pending or failed.
   * Retain uncommitted changes for recovery. A batch without staged changes may leave the current
   * snapshot in place. Commit the Git changes first, then atomically set the snapshot revision on
   * each staged Spec in DONE or UNPROCESSABLE state. A staged Spec has a null revision until commit
   * succeeds. Keep the previous processed revision when the commit does not replace its
   * publication.
   *
   * <p>Compare each existing committed item with the final candidate using SpecDiffMapper.fromStage
   * after assigning revisions. Insert the diff, link its ID from the promoted Spec and consume its
   * stage in the same transaction. First publication of a new item has no predecessor or diff.
   *
   * @param sourceId the source whose repository should be committed
   * @throws SpecSourceException with code SNAPSHOT_COMMIT_FAILED if the snapshot cannot be
   *     committed. If Git committed successfully before database promotion failed, the commit and
   *     stage records remain available for manual recovery.
   */
  void commitSnapshot(UUID sourceId);

  /**
   * Remove a source's managed files, item records and revision history. Safe to retry. The caller
   * holds the source claim through teardown.
   */
  void deleteSourceSpecs(UUID sourceId);

  /** List non-ignored items for the source, including unavailable and soft-deleted items. */
  List<Spec> items(UUID sourceId);

  /**
   * Read only the internal ID, external ID, retrieved-content hash and upstream hash for each
   * stored item.
   */
  List<SpecIdentifiers> identifiers(UUID sourceId);

  /**
   * Return Specs for the source whose processing status is UNPROCESSABLE, including ignored Specs.
   */
  List<Spec> queryUnprocessable(UUID sourceId);

  /**
   * List publication metadata for a source. Include retained soft-deleted records when requested.
   * Each model carries its deletion and staleness flags.
   */
  /** List non-ignored publications, optionally including soft-deleted records. */
  List<Spec> publications(UUID sourceId, boolean includeDeleted);

  /** Return a published, non-ignored item whose publication is visible. */
  Optional<Spec> published(UUID rawId);

  /** Return visible, non-ignored publication history in revision order, with cursors and timestamps. */
  Optional<List<RawSpecRevision>> getRevisions(UUID rawId);

  /**
   * Compare the committed Spec fields at the two history cursors. Return base values for fields that
   * differ at the target, including nested fields. Omit inaccessible items and revisions.
   */
  Optional<SpecDiff> diff(UUID rawId, String base, String target);

  /** Upsert stage metadata by Spec UUID, retaining any staged text and committed history. */
  void stage(SpecProcessingStage stage);
}
