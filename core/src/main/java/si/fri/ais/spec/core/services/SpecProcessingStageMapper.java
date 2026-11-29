package si.fri.ais.spec.core.services;

import jakarta.enterprise.context.ApplicationScoped;
import si.fri.ais.spec.core.models.Spec;
import si.fri.ais.spec.core.models.SpecProcessingStage;

/** Maps a Spec snapshot to an independent editable processing stage. */
@ApplicationScoped
public class SpecProcessingStageMapper {
  /**
   * Create a stage from the supplied snapshot, copying its mutable nested metadata.
   *
   * @param spec snapshot to use as the candidate's starting state
   * @return an editable stage with independent remote and publication metadata
   */
  public SpecProcessingStage fromSpec(Spec spec) {
    Spec.Remote remote = spec.getRemote();
    Spec.Processed processed = spec.getProcessed();
    return SpecProcessingStage.builder()
        .id(spec.getId())
        .sourceId(spec.getSourceId())
        .remote(
            remote == null
                ? null
                : Spec.Remote.builder()
                    .externalId(remote.getExternalId())
                    .externalHash(remote.getExternalHash())
                    .fileName(remote.getFileName())
                    .location(remote.getLocation())
                    .updatedAt(remote.getUpdatedAt())
                    .contentHash(remote.getContentHash())
                    .inputFormat(remote.getInputFormat())
                    .metadata(remote.getMetadata())
                    .build())
        .processed(
            processed == null
                ? null
                : Spec.Processed.builder()
                    .contentHash(processed.getContentHash())
                    .fileName(processed.getFileName())
                    .location(processed.getLocation())
                    .format(processed.getFormat())
                    .revision(processed.getRevision())
                    .build())
        .lastProcessingEvent(spec.getLastProcessingEvent())
        .lastProcessingStatus(spec.getLastProcessingStatus())
        .revision(spec.getRevision())
        .lastDiffId(spec.getLastDiffId())
        .potentiallyStale(spec.isPotentiallyStale())
        .ignored(spec.isIgnored())
        .deleted(spec.isDeleted())
        .build();
  }
}
