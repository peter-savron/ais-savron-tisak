package si.fri.ais.spec.core.mappers;

import jakarta.enterprise.context.ApplicationScoped;
import java.util.List;
import java.util.Optional;
import si.fri.ais.spec.core.models.Spec;
import si.fri.ais.spec.core.models.SpecSource;
import si.fri.ais.spec.core.models.SpecSyncResult;

@ApplicationScoped
public class SpecSyncResultMapper {
  public SpecSyncResult.Change change(Spec spec, SpecSyncResult.Change.Outcome outcome) {
    Spec.Remote remote = spec.getRemote();
    return SpecSyncResult.Change.builder()
        .event(spec.getLastProcessingEvent())
        .outcome(outcome)
        .specId(spec.getId())
        .filename(Optional.ofNullable(remote.getFileName()).orElse(remote.getExternalId()))
        .locator(Optional.ofNullable(remote.getLocation()).orElse(remote.getExternalId()))
        .build();
  }

  public SpecSyncResult result(SpecSource source, List<SpecSyncResult.Change> changes) {
    return result(source, changes, outcome(changes));
  }

  public SpecSyncResult result(
      SpecSource source, List<SpecSyncResult.Change> changes, SpecSyncResult.Outcome outcome) {
    return SpecSyncResult.builder()
        .specSourceId(source.getId())
        .specSourceName(source.getName())
        .specSourceRoot(source.getRoot())
        .status(outcome)
        .changes(changes)
        .build();
  }

  private SpecSyncResult.Outcome outcome(List<SpecSyncResult.Change> changes) {
    long errors =
        changes.stream()
            .filter(change -> change.outcome() == SpecSyncResult.Change.Outcome.ERROR)
            .count();
    if (errors > 0) {
      if (errors == changes.size()) {
        return SpecSyncResult.Outcome.FAILURE;
      }
      return SpecSyncResult.Outcome.PARTIAL_FAILURE;
    }
    if (changes.stream()
        .anyMatch(change -> change.outcome() == SpecSyncResult.Change.Outcome.UNPROCESSABLE)) {
      return SpecSyncResult.Outcome.SUCCESS_UNRESOLVED;
    }
    return SpecSyncResult.Outcome.SUCCESS;
  }
}
