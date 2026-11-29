package si.fri.ais.spec.core.services;

import jakarta.enterprise.context.ApplicationScoped;
import java.util.Objects;
import java.util.UUID;
import si.fri.ais.spec.core.models.Spec;
import si.fri.ais.spec.core.models.SpecDiff;
import si.fri.ais.spec.core.models.SpecProcessingStage;

/** Maps the previous committed snapshot and its staged successor to a reverse history entry. */
@ApplicationScoped
public class SpecDiffMapper {
  /** Map changed fields after assigning the staged revision and before promoting the stage. */
  public SpecDiff fromStage(Spec committed, SpecProcessingStage target) {
    return SpecDiff.builder()
        .id(UUID.randomUUID())
        .lastDiffId(committed.getLastDiffId())
        .sourceId(old(committed.getSourceId(), target.getSourceId()))
        .remote(diffRemote(committed.getRemote(), target.getRemote()))
        .processed(diffProcessed(committed.getProcessed(), target.getProcessed()))
        .lastProcessingEvent(old(committed.getLastProcessingEvent(), target.getLastProcessingEvent()))
        .lastProcessingStatus(old(committed.getLastProcessingStatus(), target.getLastProcessingStatus()))
        .revision(old(committed.getRevision(), target.getRevision()))
        .ignored(old(committed.isIgnored(), target.isIgnored()))
        .deleted(old(committed.isDeleted(), target.isDeleted()))
        .build();
  }

  private static Spec.Remote diffRemote(Spec.Remote before, Spec.Remote after) {
    if (before == null) return null;
    return Spec.Remote.builder()
        .externalId(old(before.getExternalId(), after == null ? null : after.getExternalId()))
        .externalHash(old(before.getExternalHash(), after == null ? null : after.getExternalHash()))
        .fileName(old(before.getFileName(), after == null ? null : after.getFileName()))
        .location(old(before.getLocation(), after == null ? null : after.getLocation()))
        .updatedAt(old(before.getUpdatedAt(), after == null ? null : after.getUpdatedAt()))
        .contentHash(old(before.getContentHash(), after == null ? null : after.getContentHash()))
        .inputFormat(old(before.getInputFormat(), after == null ? null : after.getInputFormat()))
        .metadata(old(before.getMetadata(), after == null ? null : after.getMetadata()))
        .build();
  }

  private static Spec.Processed diffProcessed(Spec.Processed before, Spec.Processed after) {
    if (before == null) return null;
    return Spec.Processed.builder()
        .contentHash(old(before.getContentHash(), after == null ? null : after.getContentHash()))
        .fileName(old(before.getFileName(), after == null ? null : after.getFileName()))
        .location(old(before.getLocation(), after == null ? null : after.getLocation()))
        .format(old(before.getFormat(), after == null ? null : after.getFormat()))
        .revision(old(before.getRevision(), after == null ? null : after.getRevision()))
        .build();
  }

  private static <T> T old(T before, T after) {
    return Objects.equals(before, after) ? null : before;
  }
}
