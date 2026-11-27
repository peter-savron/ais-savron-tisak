package si.fri.ais.spec.core.services;

import jakarta.enterprise.context.ApplicationScoped;
import java.util.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.jbosslog.JBossLog;
import si.fri.ais.spec.core.exceptions.SpecSourceException;
import si.fri.ais.spec.core.exceptions.SpecSourceException.Code;
import si.fri.ais.spec.core.models.*;
import si.fri.ais.spec.core.models.SpecSource.SyncEndState;
import si.fri.ais.spec.core.models.SpecSyncResult;
import si.fri.ais.spec.core.models.commands.*;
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
        .orElseThrow(() -> new SpecSourceException(Code.USER_UNAVAILABLE, "User unavailable"));
    var source =
        SpecSource.builder()
            .workspaceId(requireWorkspace(context))
            .id(UUID.randomUUID())
            .name(input.getName())
            .type(input.getType())
            .status(SpecSource.Status.ACTIVE)
            .root(input.getRoot())
            .subfolder(input.getSubfolder())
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
    Optional.ofNullable(input.getSubfolder()).ifPresent(specSource::setSubfolder);
    if (input.isClearSubfolder()) specSource.setSubfolder(null);
    Optional.ofNullable(input.getSelectionRules())
        .map(List::copyOf)
        .ifPresent(specSource::setSelectionRules);
    providers.get(specSource.getType()).validate(specSource);
    sources.update(specSource);
  }

  public void delete(SpecSourceContext context) {
    SpecSource specSource = requireActiveSource(context);
    sources.delete(specSource.getId());
  }

  public SpecSyncResult sync(SpecSourceContext context) {
    SpecSource specSource = requireActiveSource(context);
    specSource.setStatus(SpecSource.Status.SYNCING);
    sources.update(specSource);
    try {
      var result = synchronizer.process(specSource);
      specSource.setLastSyncResult(syncEndState(result));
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

  private SyncEndState syncEndState(SpecSyncResult result) {
    if (result.specs().stream()
        .anyMatch(original -> original.getProcessingStatus() == Spec.ProcessingStatus.FAILED)) {
      return SyncEndState.PARTIAL_FAILURE;
    }
    if (result.specs().stream()
        .anyMatch(
            original -> original.getProcessingStatus() == Spec.ProcessingStatus.UNPROCESSABLE)) {
      return SyncEndState.SUCCESS_UNPROCESSABLE_DOCS;
    }
    return SyncEndState.SUCCESS;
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
        .orElseThrow(
            () -> new SpecSourceException(Code.WORKSPACE_UNAVAILABLE, "Workspace unavailable"));
  }

  private SpecSource requireActiveSource(SpecSourceContext context) {
    requireWorkspace(workspaceContext(context));
    return sources
        .source(context.sourceId())
        .filter(source -> context.workspaceId().equals(source.getWorkspaceId()))
        .orElseThrow(() -> new SpecSourceException(Code.SOURCE_UNAVAILABLE, "Source unavailable"));
  }
}
