package si.fri.ais.spec.integrations.local.impl;

import com.arcadedb.database.Database;
import com.arcadedb.database.Document;
import com.arcadedb.query.sql.executor.ResultSet;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import si.fri.ais.common.integration.local.arcadedb.scripts.CommonArcadeDbScripts;
import si.fri.ais.spec.core.exceptions.SpecSourceBusyException;
import si.fri.ais.spec.core.exceptions.SpecSourceException;
import si.fri.ais.spec.core.models.Spec;
import si.fri.ais.spec.core.models.SpecIdentifiers;
import si.fri.ais.spec.core.models.SpecProcessingStage;
import si.fri.ais.spec.core.models.SpecSource;
import si.fri.ais.spec.integrations.local.mappers.SpecVertexMapper;
import si.fri.ais.spec.integrations.local.values.SpecArcadeDbValues;

/** ArcadeDB queries and transaction lock commands for local Spec storage. */
@ApplicationScoped
public class SpecQueries {
  static final String SOURCE_TYPE = "SpecSource";
  private static final String WORKSPACE_ID = "workspaceId";
  static final String SOURCE_STATUS = "status";
  private static final String SQL = "sql";
  private static final String SOURCE_QUERY = "SELECT FROM %s WHERE sourceId = ?";
  private static final String LOCK_TYPES = "LOCK TYPE ";
  private static final String VISIBLE_ITEMS = " AND ignored = false";
  private static final String PROCESSING_STATUS_FILTER = " AND lastProcessingStatus = ?";
  private static final String IDENTIFIER_QUERY =
      "SELECT id, externalId, remote.contentHash AS hash, remote.externalHash AS externalHash FROM Spec WHERE sourceId = ?";
  private static final String IDENTIFIER_HASH = "hash";
  private static final String IDENTIFIER_EXTERNAL_HASH = "externalHash";

  private final Database database;
  private final SpecVertexMapper vertexMapper;

  public SpecQueries(Database database, SpecVertexMapper vertexMapper) {
    this.database = database;
    this.vertexMapper = vertexMapper;
  }

  /** Reads a committed Spec with its source staleness flag. */
  Optional<Spec> get(UUID rawId) {
    return find(SpecArcadeDbValues.SPEC_TYPE, rawId)
        .map(document -> {
          UUID sourceId = UUID.fromString(document.getString(SpecArcadeDbValues.SOURCE_ID));
          return vertexMapper.readSpec(document.asVertex(), isSyncing(sourceId));
        });
  }

  /** Reads a detached stage by Spec UUID. */
  Optional<SpecProcessingStage> getStage(UUID rawId) {
    return find(SpecArcadeDbValues.STAGE_TYPE, rawId).map(vertexMapper::readStage);
  }

  /** Lists detached stages for the source. */
  List<SpecProcessingStage> getStaged(UUID sourceId) {
    return records(SpecArcadeDbValues.STAGE_TYPE, sourceId).stream()
        .map(vertexMapper::readStage)
        .toList();
  }

  /** Lists non-ignored committed items for the source. */
  List<Spec> items(UUID sourceId) {
    return snapshots(sourceId, VISIBLE_ITEMS);
  }

  /** Lists unprocessable items, including ignored items. */
  List<Spec> queryUnprocessable(UUID sourceId) {
    return snapshots(
        sourceId, PROCESSING_STATUS_FILTER, Spec.ProcessingStatus.UNPROCESSABLE.name());
  }

  /** Lists visible publications with optional retired items. */
  List<Spec> publications(UUID sourceId, boolean includeDeleted) {
    return snapshots(sourceId, VISIBLE_ITEMS).stream()
        .filter(spec -> spec.getProcessed() != null && (includeDeleted || !spec.isDeleted()))
        .toList();
  }

  /** Finds an ordinary visible publication by Spec UUID. */
  Optional<Spec> published(UUID rawId) {
    return get(rawId).filter(this::isVisiblePublication);
  }

  /** Projects the identifiers and hashes used during synchronization. */
  List<SpecIdentifiers> identifiers(UUID sourceId) {
    try (ResultSet results = database.query(SQL, IDENTIFIER_QUERY, sourceId.toString())) {
      return results.stream()
          .map(result ->
              SpecIdentifiers.builder()
                  .id(UUID.fromString(result.getProperty(SpecArcadeDbValues.ID)))
                  .externalId(result.getProperty(SpecArcadeDbValues.EXTERNAL_ID))
                  .hash(result.getProperty(IDENTIFIER_HASH))
                  .externalHash(result.getProperty(IDENTIFIER_EXTERNAL_HASH))
                  .build())
          .toList();
    }
  }

  /** Applies ordinary publication visibility to a current or historical snapshot. */
  boolean isVisiblePublication(Spec spec) {
    return spec.getProcessed() != null && !spec.isIgnored() && !spec.isDeleted();
  }

  /** Walks the newest-to-oldest history through outgoing edges and returns detached snapshots. */
  List<Spec> history(Spec current) {
    List<Spec> history = new ArrayList<>();
    history.add(current);
    UUID previousId = current.getLastDiffId();
    while (previousId != null) {
      Spec previous =
          vertexMapper.readPreviousSnapshot(
              find(SpecArcadeDbValues.DIFF_TYPE, previousId).orElseThrow().asVertex());
      history.add(previous);
      previousId = previous.getLastDiffId();
    }
    return history;
  }

  /** Lists detached source snapshots with the requested typed filter. */
  private List<Spec> snapshots(UUID sourceId, String filter, Object... filterArguments) {
    Object[] arguments = new Object[filterArguments.length + 1];
    arguments[0] = sourceId.toString();
    System.arraycopy(filterArguments, 0, arguments, 1, filterArguments.length);
    boolean stale = isSyncing(sourceId);
    try (ResultSet results =
        database.query(
            SQL, SOURCE_QUERY.formatted(SpecArcadeDbValues.SPEC_TYPE) + filter, arguments)) {
      return results.stream()
          .map(result -> vertexMapper.readSpec(result.getElement().orElseThrow().asVertex(), stale))
          .toList();
    }
  }

  /** Finds records by source while closing the query cursor before they are modified. */
  List<Document> records(String type, UUID sourceId) {
    try (ResultSet results =
        database.query(SQL, SOURCE_QUERY.formatted(type), sourceId.toString())) {
      return results.stream().map(result -> result.getElement().orElseThrow()).toList();
    }
  }

  /** Finds a record by its application UUID. */
  Optional<Document> find(String type, UUID id) {
    return CommonArcadeDbScripts.searchById(database, type, id);
  }

  /** Checks whether the source registration schema is available. */
  boolean hasSourceType() {
    return database.getSchema().existsType(SOURCE_TYPE);
  }

  /** Reads the source registration used for the status and filesystem path. */
  Optional<Document> findSource(UUID sourceId) {
    return hasSourceType() ? find(SOURCE_TYPE, sourceId) : Optional.empty();
  }

  /** Resolves the source's workspace without crossing into workspace storage metadata. */
  UUID workspaceId(UUID sourceId) {
    return workspaceId(requireSource(sourceId));
  }

  /** Reads the workspace UUID from an already loaded source registration. */
  UUID workspaceId(Document registration) {
    return UUID.fromString(registration.getString(WORKSPACE_ID));
  }

  /** Returns the registration or reports a missing source. */
  Document requireSource(UUID sourceId) {
    return findSource(sourceId)
        .orElseThrow(() ->
            new SpecSourceException(
                SpecSourceException.Code.SOURCE_UNAVAILABLE, "Source unavailable: " + sourceId));
  }

  /** Reports whether it is currently possible to observe a stale committed snapshot. */
  private boolean isSyncing(UUID sourceId) {
    return findSource(sourceId)
        .map(source -> SpecSource.Status.SYNCING.name().equals(source.getString(SOURCE_STATUS)))
        .orElse(false);
  }

  /** Prevents stage writes or promotion unless core has claimed the source. */
  void requireSyncing(UUID sourceId) {
    if (!SpecSource.Status.SYNCING
        .name()
        .equals(requireSource(sourceId).getString(SOURCE_STATUS))) {
      throw new SpecSourceBusyException("Source is not syncing: " + sourceId);
    }
  }
}
