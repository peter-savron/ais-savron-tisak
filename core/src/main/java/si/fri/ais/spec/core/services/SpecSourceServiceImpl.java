package si.fri.ais.spec.core.services;

import jakarta.enterprise.context.ApplicationScoped;
import java.util.*;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.jbosslog.JBossLog;
import si.fri.ais.spec.core.exceptions.SpecSourceBusyException;
import si.fri.ais.spec.core.exceptions.SpecSourceException;
import si.fri.ais.spec.core.models.*;
import si.fri.ais.spec.core.models.SpecSyncResult;
import si.fri.ais.spec.core.models.commands.*;
import si.fri.ais.spec.core.ports.incoming.SpecProvider;
import si.fri.ais.spec.core.ports.incoming.SpecRepository;
import si.fri.ais.spec.core.ports.incoming.SpecSourceRepository;
import si.fri.ais.spec.core.ports.outgoing.*;
import si.fri.ais.user.core.ports.outgoing.UserService;
import si.fri.ais.workspace.core.models.WorkspaceContext;
import si.fri.ais.workspace.core.ports.outgoing.WorkspaceService;

@JBossLog
@ApplicationScoped
@RequiredArgsConstructor
public class SpecSourceServiceImpl implements SpecSourceService {
  private final SpecSourceRepository sources;
  private final SpecRepository specs;
  private final WorkspaceService workspaces;
  private final UserService users;
  private final SpecProviders providers;
  private final SpecSynchronizer synchronizer;

  public List<String> availableTypes() {
    return providers.types();
  }

  public String describeConfiguration(String type) {
    return providers.get(type).describeConfiguration();
  }

  public SpecSource create(WorkspaceContext context, SpecSourceCreate input) {
    users
        .getUser(context.userId())
        .orElseThrow(() ->
            new SpecSourceException(SpecSourceException.Code.USER_UNAVAILABLE, "User unavailable"));
    var source =
        SpecSource.builder()
            .workspaceId(requireWorkspace(context))
            .id(UUID.randomUUID())
            .name(input.getName())
            .type(input.getType())
            .status(SpecSource.Status.ACTIVE)
            .root(input.getRoot())
            .partition(input.getSubfolder())
            .selectionRules(List.copyOf(input.getSelectionRules()))
            .build();
    providers.get(source.getType()).validate(source);
    sources.create(source);
    return source;
  }

  public Optional<SpecSource> get(SpecSourceContext context) {
    return workspace(workspaceContext(context))
        .flatMap(id ->
            sources
                .source(context.sourceId())
                .filter(source -> id.equals(source.getWorkspaceId())));
  }

  public List<SpecSource> list(WorkspaceContext context) {
    return sources.sources(requireWorkspace(context));
  }

  public void update(SpecSourceUpdate input) {
    SpecSource specSource = requireActiveSource(input.getContext());
    Optional.ofNullable(input.getRoot()).ifPresent(specSource::setRoot);
    Optional.ofNullable(input.getSubfolder()).ifPresent(specSource::setPartition);
    if (input.isClearSubfolder()) specSource.setPartition(null);
    Optional.ofNullable(input.getSelectionRules())
        .map(List::copyOf)
        .ifPresent(specSource::setSelectionRules);
    providers.get(specSource.getType()).validate(specSource);
    sources.update(specSource);
  }

  public void delete(SpecSourceContext context) {
    SpecSource specSource = requireActiveSource(context);
    specs.deleteSourceSpecs(specSource.getId());
    sources.delete(specSource.getId());
  }

  public List<SpecSyncResult> sync(SpecSourceContext context) {
    return synchronize(context, this::syncBatches);
  }

  private List<SpecSyncResult> syncBatches(SpecSource source) {
    if (synchronizer.hasUncommittedWork(source)) {
      throw new SpecSourceException(
          SpecSourceException.Code.UNCOMMITTED_WORK,
          "Resolve pending or failed staged items before starting a new sync");
    }
    SpecProvider provider = providers.get(source.getType());
    List<SpecSyncResult> results = new ArrayList<>();
    SpecSyncEvent batch;
    String cursor = source.getLastSyncCursor();
    do {
      try {
        batch = provider.discover(source, cursor);
      } catch (RuntimeException e) {
        log.warn("Discovery failed for source " + source.getId(), e);
        results.add(synchronizer.failureBeforeProcessing(source));
        break;
      }

      try {
        SpecSyncResult result = synchronizer.process(source, provider, batch);
        results.add(result);
        if (!result.status().isSuccess()) {
          break;
        }
      } catch (Exception e) {
        log.error("Syncing the spec failed.", e);
        results.add(synchronizer.failureBeforeProcessing(source));
        break;
      }

      cursor = batch.hasNext() ? batch.nextCursor() : batch.cursor();
      source.setLastSyncCursor(cursor);
      sources.update(source);
    } while (batch.hasNext());
    return List.copyOf(results);
  }

  public SpecSyncResult handleUnprocessed(SpecSourceContext context) {
    return synchronize(context, synchronizer::handleUnprocessed);
  }

  public SpecSyncResult recoverFailures(SpecSourceContext context) {
    return synchronize(context, synchronizer::recoverFailures);
  }

  /** Handles locking of SpecSource for synchronization. */
  private <T> T synchronize(SpecSourceContext context, Function<SpecSource, T> operation) {
    SpecSource specSource = requireActiveSource(context);
    if (specSource.getStatus() != SpecSource.Status.ACTIVE) {
      throw new SpecSourceBusyException("Source is not active");
    }
    specSource.setStatus(SpecSource.Status.SYNCING);
    sources.update(specSource);
    try {
      T result = operation.apply(specSource);
      specSource.setStatus(SpecSource.Status.ACTIVE);
      sources.update(specSource);
      return result;
    } catch (Exception e) {
      try {
        specSource.setStatus(SpecSource.Status.ACTIVE);
        sources.update(specSource);
      } catch (Exception ex) {
        log.error("Could not reactivate the source.", ex);
      }
      throw e;
    }
  }

  public List<Spec> items(SpecSourceContext context) {
    return get(context).map(source -> specs.items(source.getId())).orElseGet(List::of);
  }

  private WorkspaceContext workspaceContext(SpecSourceContext context) {
    return new WorkspaceContext(context.userId(), context.workspaceId());
  }

  private Optional<UUID> workspace(WorkspaceContext context) {
    return workspaces.getWorkspace(context).map(w -> context.workspaceId());
  }

  private UUID requireWorkspace(WorkspaceContext context) {
    return workspace(context)
        .orElseThrow(() ->
            new SpecSourceException(
                SpecSourceException.Code.WORKSPACE_UNAVAILABLE, "Workspace unavailable"));
  }

  private SpecSource requireActiveSource(SpecSourceContext context) {
    requireWorkspace(workspaceContext(context));
    return sources
        .source(context.sourceId())
        .filter(source -> context.workspaceId().equals(source.getWorkspaceId()))
        .orElseThrow(() ->
            new SpecSourceException(
                SpecSourceException.Code.SOURCE_UNAVAILABLE, "Source unavailable"));
  }
}
