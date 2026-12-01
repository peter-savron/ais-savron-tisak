package si.fri.ais.spec.core.services;

import static java.util.Optional.empty;
import static java.util.Optional.ofNullable;

import jakarta.enterprise.context.ApplicationScoped;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.jbosslog.JBossLog;
import si.fri.ais.common.core.ports.outgoing.FileProcessor;
import si.fri.ais.common.core.utils.files.ResettableFile;
import si.fri.ais.common.core.utils.files.ResettableTempFile;
import si.fri.ais.spec.core.exceptions.DocumentProcessingException;
import si.fri.ais.spec.core.exceptions.SpecSourceReadException;
import si.fri.ais.spec.core.mappers.SpecProcessingStageMapper;
import si.fri.ais.spec.core.mappers.SpecSyncResultMapper;
import si.fri.ais.spec.core.models.*;
import si.fri.ais.spec.core.models.SpecSyncResult;
import si.fri.ais.spec.core.ports.incoming.SpecProvider;
import si.fri.ais.spec.core.ports.incoming.SpecRepository;

// TODO some error handling is misssing
@JBossLog
@ApplicationScoped
@RequiredArgsConstructor
class SpecSynchronizer {
  private final FileProcessor processor;
  private final SpecProviders providers;
  private final SpecRepository specs;
  private final SpecSyncResultMapper resultMapper;
  private final SpecProcessingStageMapper stageMapper;

  /** Applies one provider batch and returns the outcomes for its processed items. */
  public SpecSyncResult process(SpecSource source, SpecProvider provider, SpecSyncEvent batch) {
    List<SpecSyncEvent.Change> discovered = batch.changes();
    SpecIndex existing = new SpecIndex(specs.identifiers(source.getId()));
    List<SpecSyncResult.Change> changes = new ArrayList<>();
    // TODO step should be added to normalize RemoteSpec changes (like A modify A->B and B->C
    //  modify(C) moves should be minimized to move(A,C) so no duplicate external ids could be
    //  present in the index and there is no issue with the changes being applied in the wrong order
    // The provider supplies normalized changes within each batch.
    processMoved(source, provider, discovered, existing, changes);
    processModified(source, provider, discovered, existing, changes);
    List<SpecProcessingStage> deleted = processDeleted(discovered, existing);
    deleted.forEach(
        spec -> changes.add(resultMapper.change(spec, SpecSyncResult.Change.Outcome.SUCCESS)));
    return complete(source, changes);
  }

  /** Reports a failure that prevented a batch from being processed. */
  SpecSyncResult failureBeforeProcessing(SpecSource source) {
    return resultMapper.result(source, List.of(), SpecSyncResult.Outcome.FAILURE);
  }

  /** Persists moved item metadata, then reads and converts each moved item's current content. */
  private void processMoved(
      SpecSource source,
      SpecProvider provider,
      List<SpecSyncEvent.Change> discovered,
      SpecIndex existing,
      List<SpecSyncResult.Change> changes) {
    List<SpecProcessingStage> moved =
        discovered.stream()
            .filter(item -> item.event() == SpecProcessingEvent.MOVED)
            .map(remote -> resolveMovedSpec(source, remote, existing))
            .toList();
    processDiscovered(source, provider, moved, changes);
  }

  /** Persists new or modified item metadata before reading and converting its content. */
  private void processModified(
      SpecSource source,
      SpecProvider provider,
      List<SpecSyncEvent.Change> discovered,
      SpecIndex existing,
      List<SpecSyncResult.Change> changes) {
    List<SpecProcessingStage> modified = specsToUpdate(source, discovered, existing);
    processDiscovered(source, provider, modified, changes);
  }

  private void processDiscovered(
      SpecSource source,
      SpecProvider provider,
      List<SpecProcessingStage> discovered,
      List<SpecSyncResult.Change> changes) {
    for (SpecProcessingStage spec : discovered) {
      if (spec.getLastProcessingStatus() == Spec.ProcessingStatus.UNPROCESSABLE) {
        spec.setRevision(null);
        specs.stage(spec);
        continue;
      }
      changes.add(processChange(source, provider, spec));
    }
  }

  /** Applies confirmed deletions after moves and content changes have been handled. */
  private List<SpecProcessingStage> processDeleted(
      List<SpecSyncEvent.Change> discovered, SpecIndex existing) {
    return discovered.stream()
        .filter(remote -> remote.event() == SpecProcessingEvent.DELETED)
        .map(remote -> delete(remote, existing))
        .flatMap(Optional::stream)
        .toList();
  }

  public SpecSyncResult handleUnprocessed(SpecSource source) {
    return retry(
        source,
        specs.queryUnprocessable(source.getId()).stream().map(stageMapper::fromSpec).toList());
  }

  public SpecSyncResult recoverFailures(SpecSource source) {
    // TODO it should reissue discover call also, it should read from Staged, orElse create the new
    return retry(source, specs.getStaged(source.getId()));
  }

  boolean hasUncommittedWork(SpecSource source) {
    return !specs.getStaged(source.getId()).isEmpty();
  }

  private SpecSyncResult retry(SpecSource source, List<SpecProcessingStage> candidates) {
    if (candidates.isEmpty()) {
      return resultMapper.result(source, List.of());
    }
    SpecProvider provider = providers.get(source.getType());
    List<SpecSyncResult.Change> changes = new ArrayList<>();
    for (SpecProcessingStage spec : candidates) {
      if (spec.getLastProcessingEvent() == SpecProcessingEvent.DELETED) {
        continue;
      }
      spec.setRevision(null);
      changes.add(resultMapper.change(spec, processContent(source, provider, spec)));
    }
    return complete(source, changes);
  }

  private SpecSyncResult complete(SpecSource source, List<SpecSyncResult.Change> changes) {
    SpecSyncResult result = resultMapper.result(source, changes);
    if (result.status() == SpecSyncResult.Outcome.FAILURE
        || result.status() == SpecSyncResult.Outcome.PARTIAL_FAILURE) {
      return result;
    }
    specs.commitSync(source.getId());
    return result;
  }

  /** Builds the NEW, UPDATED or REINTEGRATED Specs represented by modified discovery records. */
  private List<SpecProcessingStage> specsToUpdate(
      SpecSource source, List<SpecSyncEvent.Change> discovered, SpecIndex existing) {

    return discovered.stream()
        .filter(item ->
            item.event() == SpecProcessingEvent.NEW || item.event() == SpecProcessingEvent.UPDATED)
        .map(remote -> resolveModified(source, remote, existing))
        .toList();
  }

  /**
   * Finds a moved Spec by its previous key or content hash, or creates a new Spec at the target
   * key.
   */
  private SpecProcessingStage resolveMovedSpec(
      SpecSource source, SpecSyncEvent.Change remote, SpecIndex existing) {
    Optional<SpecProcessingStage> sourceSpec =
        existing.byExternalId(remote.movedFrom()).flatMap(ids -> processingStage(ids.id()));
    Optional<SpecProcessingStage> targetSpec =
        existing.byExternalId(remote.movedTo()).flatMap(ids -> processingStage(ids.id()));

    // TODO to avoid duplicated external ids, we should see either source and target exist (if both
    // exist we delete source and UPDATE target)...
    if (sourceSpec.isPresent() && targetSpec.isPresent()) {
      stageDeletion(sourceSpec.get());
      // TODO moved Target should be handled here -> also why is there
    }

    // TODO rewrite so to avoid ternary operator
    return (targetSpec.isPresent() ? targetSpec : sourceSpec)
        .map(spec -> {
          spec.getRemote().setExternalId(remote.movedTo());
          spec.getRemote().setExternalHash(remote.externalHash());
          spec.getRemote().setUpdatedAt(remote.updatedAt());
          spec.setLastProcessingEvent(
              spec.isDeleted() || spec.getLastProcessingEvent() == SpecProcessingEvent.DELETED
                  ? SpecProcessingEvent.REINTEGRATED
                  : SpecProcessingEvent.MOVED);
          return spec;
        })
        .orElseGet(() ->
            SpecProcessingStage.builder()
                .id(UUID.randomUUID())
                .sourceId(source.getId())
                .remote(
                    Spec.Remote.builder()
                        .externalId(remote.movedTo())
                        .externalHash(remote.externalHash())
                        .updatedAt(remote.updatedAt())
                        .build())
                .lastProcessingEvent(SpecProcessingEvent.NEW)
                .lastProcessingStatus(Spec.ProcessingStatus.PENDING)
                .build());
  }

  /**
   * Resolves a modified record by external key or hash and updates its pending metadata in place.
   */
  private SpecProcessingStage resolveModified(
      SpecSource source, SpecSyncEvent.Change remote, SpecIndex existing) {
    // Try resolving by external id
    Optional<SpecProcessingStage> byId = resolveModifiedById(remote, existing);
    if (byId.isPresent()) return byId.get();

    // Try matching hash (spec implicitly moved)
    if (remote.event() == SpecProcessingEvent.UPDATED) {
      Optional<SpecProcessingStage> byHash = resolveModifiedByHash(remote, existing);
      if (byHash.isPresent()) return byHash.get();
    }

    // No match create new
    return SpecProcessingStage.builder()
        .id(UUID.randomUUID())
        .sourceId(source.getId())
        .remote(
            Spec.Remote.builder()
                .externalId(remote.externalId())
                .externalHash(remote.externalHash())
                .updatedAt(remote.updatedAt())
                .metadata(remote.externalId())
                .build())
        .lastProcessingEvent(SpecProcessingEvent.NEW)
        .lastProcessingStatus(Spec.ProcessingStatus.PENDING)
        .build();
  }

  Optional<SpecProcessingStage> resolveModifiedById(SpecSyncEvent.Change remote, SpecIndex index) {
    return index
        .byExternalId(remote.externalId())
        .flatMap(ids -> processingStage(ids.id()))
        .map(spec -> {
          spec.setLastProcessingEvent(
              spec.isDeleted() ? SpecProcessingEvent.REINTEGRATED : SpecProcessingEvent.UPDATED);
          ofNullable(remote.externalHash()).ifPresent(spec.getRemote()::setExternalHash);
          spec.getRemote().setUpdatedAt(remote.updatedAt());
          return spec;
        });
  }

  /**
   * If there is a singular spec that matches the hash returns it, else rss eturns an empty
   * optional.
   */
  private Optional<SpecProcessingStage> resolveModifiedByHash(
      SpecSyncEvent.Change remote, SpecIndex index) {
    List<SpecIdentifiers> hits = index.byExternalHash(remote.externalHash());
    if (hits.isEmpty()) {
      return Optional.empty();
    } else if (hits.size() > 1) {
      log.debugf(
          "Multiple files have the same hash [%s] of an remote %",
          hits.stream().map(SpecIdentifiers::id).toList().toString());
      return empty();
    }

    // If the external id was not matched but hash matched it is safe to assume it moved
    return hits.stream()
        .findFirst()
        .map(SpecIdentifiers::id)
        .flatMap(this::processingStage)
        .map(spec -> {
          spec.getRemote().setExternalId(remote.externalId());
          spec.getRemote().setExternalHash(remote.externalHash());
          spec.getRemote().setUpdatedAt(remote.updatedAt());
          spec.setLastProcessingEvent(
              spec.isDeleted() || spec.getLastProcessingEvent() == SpecProcessingEvent.DELETED
                  ? SpecProcessingEvent.REINTEGRATED
                  : SpecProcessingEvent.MOVED);
          return spec;
        });
  }

  /**
   * Marks an existing item deleted only when the scan confirms deletion and no move/change protects
   * it.
   */
  private Optional<SpecProcessingStage> delete(SpecSyncEvent.Change remote, SpecIndex existing) {
    return existing
        .byExternalId(remote.externalId())
        .flatMap(x -> processingStage(x.id()))
        .map(this::stageDeletion);
  }

  private SpecProcessingStage stageDeletion(SpecProcessingStage spec) {
    discardUnpublishedContent(spec);
    spec.setDeleted(true);
    spec.setLastProcessingEvent(SpecProcessingEvent.DELETED);
    spec.setLastProcessingStatus(Spec.ProcessingStatus.DONE);
    spec.setRevision(null);
    specs.stage(spec);
    return spec;
  }

  private void discardUnpublishedContent(SpecProcessingStage spec) {
    if (spec.getProcessed() != null && spec.getProcessed().getFileName() == null) {
      spec.setProcessed(specs.get(spec.getId()).map(Spec::getProcessed).orElse(null));
    }
  }

  private SpecSyncResult.Change processChange(
      SpecSource source, SpecProvider provider, SpecProcessingStage spec) {
    spec.setLastProcessingStatus(Spec.ProcessingStatus.PENDING);
    spec.setRevision(null);
    specs.stage(spec);
    return resultMapper.change(spec, processContent(source, provider, spec));
  }

  /** Load an existing stage or map the committed Spec to a new stage in core. */
  private Optional<SpecProcessingStage> processingStage(UUID specId) {
    return specs.getStage(specId).or(() -> specs.get(specId).map(stageMapper::fromSpec));
  }

  /** Reads the source, converts it and stages a publication or records the attempt's failure. */
  private SpecSyncResult.Change.Outcome processContent(
      SpecSource source, SpecProvider provider, SpecProcessingStage spec) {
    Spec.Remote remote = spec.getRemote();
    Spec.Processed previousPublication = spec.getProcessed();
    log.debugf("Processing spec %s from source %s", remote.getExternalId(), source.getId());
    try (ResettableFile observed =
        provider.read(source, remote.getExternalId(), source.getLastSyncCursor())) {

      if (observed == null) {
        spec.setLastProcessingStatus(Spec.ProcessingStatus.FAILED);
        specs.stage(spec);
        return SpecSyncResult.Change.Outcome.ERROR;
      }

      String newContentHash = contentHash(observed.openStream());
      String oldContentHash = remote.getContentHash();
      Boolean wasDeleted = spec.getDeleted();

      if (!Boolean.TRUE.equals(spec.getDeleted()) && newContentHash.equals(oldContentHash)) {
        if (spec.getLastProcessingEvent() != SpecProcessingEvent.MOVED) {
          spec.setLastProcessingEvent(SpecProcessingEvent.NO_CHANGE);
        }
        spec.setLastProcessingStatus(Spec.ProcessingStatus.DONE);
        specs.stage(spec);
        return SpecSyncResult.Change.Outcome.SUCCESS;
      }

      try (ResettableTempFile staging = ResettableTempFile.create("spec-content-", ".tmp")) {
        String format;
        try (OutputStream destination = Files.newOutputStream(staging.path())) {
          format = processor.process(observed.path(), destination);
        }
        spec.setProcessed(
            Spec.Processed.builder()
                .contentHash(contentHash(staging.openStream()))
                .format(format)
                .build());
        spec.setLastProcessingStatus(Spec.ProcessingStatus.DONE);
        try (InputStream publication = staging.openStream()) {
          remote.setContentHash(newContentHash);
          spec.setDeleted(false);
          specs.stage(spec, publication);
        } catch (Exception e) {
          spec.setDeleted(wasDeleted);
          remote.setContentHash(oldContentHash);
          throw e;
        }
      }
      return SpecSyncResult.Change.Outcome.SUCCESS;
    } catch (DocumentProcessingException e) {
      log.warnf(
          e, "Could not process spec %s from source %s", remote.getExternalId(), source.getId());
      discardUnpublishedContent(spec);
      spec.setLastProcessingStatus(Spec.ProcessingStatus.UNPROCESSABLE);
      specs.stage(spec);
      return SpecSyncResult.Change.Outcome.UNPROCESSABLE;
    } catch (SpecSourceReadException | IOException | RuntimeException e) {
      log.warn(
          "Could not sync spec " + remote.getExternalId() + " from source " + source.getId(), e);
      spec.setProcessed(previousPublication);
      spec.setLastProcessingStatus(Spec.ProcessingStatus.FAILED);
      specs.stage(spec);
      return SpecSyncResult.Change.Outcome.ERROR;
    }
  }

  /** Computes the SHA-256 hash of the retrieved source file. */
  private String contentHash(InputStream document) throws IOException {
    try (DigestInputStream content =
        new DigestInputStream(document, MessageDigest.getInstance("SHA-256"))) {
      content.transferTo(OutputStream.nullOutputStream());
      return HexFormat.of().formatHex(content.getMessageDigest().digest());
    } catch (NoSuchAlgorithmException e) {
      throw new IOException("SHA-256 is unavailable", e);
    }
  }
}
