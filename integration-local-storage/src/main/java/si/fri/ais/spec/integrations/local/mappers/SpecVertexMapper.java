package si.fri.ais.spec.integrations.local.mappers;

import com.arcadedb.database.Document;
import com.arcadedb.database.MutableDocument;
import com.arcadedb.graph.MutableVertex;
import com.arcadedb.graph.Vertex;
import jakarta.enterprise.context.ApplicationScoped;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import si.fri.ais.spec.core.models.Spec;
import si.fri.ais.spec.core.models.SpecDiff;
import si.fri.ais.spec.core.models.SpecProcessingEvent;
import si.fri.ais.spec.core.models.SpecProcessingStage;
import si.fri.ais.spec.integrations.local.values.SpecArcadeDbValues;

/** Maps Spec metadata into ArcadeDB records owned by the caller's transaction. */
@ApplicationScoped
public class SpecVertexMapper {
  private static final String EXTERNAL_HASH = "externalHash";
  private static final String FILE_NAME = "fileName";
  private static final String LOCATION = "location";
  private static final String UPDATED_AT = "updatedAt";
  private static final String CONTENT_HASH = "contentHash";
  private static final String INPUT_FORMAT = "inputFormat";
  private static final String METADATA = "metadata";
  private static final String FORMAT = "format";

  /** Copies committed metadata to a mutable vertex. The caller saves the vertex. */
  public void updateSpecVertex(Spec spec, MutableVertex vertex) {
    updateSnapshot(spec, vertex);
  }

  /** Copies staged metadata to a mutable document. The caller saves the document. */
  public void updateStageDocument(SpecProcessingStage stage, MutableDocument document) {
    updateSnapshot(stage, document);
    document.remove(SpecArcadeDbValues.REVISION);
    setOrRemove(document, SpecArcadeDbValues.LAST_DIFF_ID, stage.getLastDiffId());
  }

  /** Copies sparse reverse metadata to a mutable vertex. The caller saves the vertex. */
  public void updateDiffVertex(SpecDiff diff, MutableVertex vertex) {
    updateMetadata(diff, vertex);
    setOrRemove(vertex, SpecArcadeDbValues.IGNORED, diff.getIgnored());
    setOrRemove(vertex, SpecArcadeDbValues.DELETED, diff.getDeleted());
  }

  /** Reads a detached committed snapshot, resolving the latest diff from its outgoing edge. */
  public Spec readSpec(Vertex vertex, boolean potentiallyStale) {
    return readSnapshot(vertex.toMap(false), Spec.builder())
        .lastDiffId(linkedDiffId(vertex, SpecArcadeDbValues.LATEST_DIFF_EDGE))
        .potentiallyStale(potentiallyStale)
        .build();
  }

  /** Reads a detached processing candidate. Stages are documents and retain their predecessor ID. */
  public SpecProcessingStage readStage(Document document) {
    return readSnapshot(document.toMap(false), SpecProcessingStage.builder()).build();
  }

  /** Reconstructs the exact previous committed snapshot from a history vertex. */
  public Spec readPreviousSnapshot(Vertex vertex) {
    return readSnapshot(vertex.getMap(SpecArcadeDbValues.PREVIOUS_SNAPSHOT), Spec.builder())
        .lastDiffId(linkedDiffId(vertex, SpecArcadeDbValues.PREVIOUS_DIFF_EDGE))
        .build();
  }

  /** Returns the linked history ID for the requested outgoing edge type, when present. */
  private UUID linkedDiffId(Vertex vertex, String edgeType) {
    for (Vertex diff : vertex.getVertices(Vertex.DIRECTION.OUT, edgeType)) {
      return UUID.fromString(diff.getString(SpecArcadeDbValues.ID));
    }
    return null;
  }

  /** Populates the snapshot fields shared by committed, historical and staged records. */
  private <S extends Spec> Spec.SpecBuilder<S, ?> readSnapshot(
      Map<String, Object> fields, Spec.SpecBuilder<S, ?> builder) {
    return builder
        .id(uuid(fields, SpecArcadeDbValues.ID))
        .sourceId(uuid(fields, SpecArcadeDbValues.SOURCE_ID))
        .lastDiffId(uuid(fields, SpecArcadeDbValues.LAST_DIFF_ID))
        .revision((String) fields.get(SpecArcadeDbValues.REVISION))
        .lastProcessingEvent(SpecProcessingEvent.valueOf(
            (String) fields.get(SpecArcadeDbValues.LAST_PROCESSING_EVENT)))
        .lastProcessingStatus(Spec.ProcessingStatus.valueOf(
            (String) fields.get(SpecArcadeDbValues.LAST_PROCESSING_STATUS)))
        .ignored(Boolean.TRUE.equals(fields.get(SpecArcadeDbValues.IGNORED)))
        .deleted(Boolean.TRUE.equals(fields.get(SpecArcadeDbValues.DELETED)))
        .vectorProcessingQueued(
            Boolean.TRUE.equals(fields.get(SpecArcadeDbValues.VECTOR_PROCESSING_QUEUED)))
        .vectorProcessingDone(
            Boolean.TRUE.equals(fields.get(SpecArcadeDbValues.VECTOR_PROCESSING_DONE)))
        .remote(readRemote((Map<?, ?>) fields.get(SpecArcadeDbValues.REMOTE)))
        .processed(readProcessed((Map<?, ?>) fields.get(SpecArcadeDbValues.PROCESSED)));
  }

  /** Reads a nullable UUID stored as text. */
  private UUID uuid(Map<String, Object> fields, String name) {
    return Optional.ofNullable((String) fields.get(name)).map(UUID::fromString).orElse(null);
  }

  /** Decodes the upstream observation. */
  private Spec.Remote readRemote(Map<?, ?> fields) {
    String updatedAt = (String) fields.get(UPDATED_AT);
    return Spec.Remote.builder()
        .externalId((String) fields.get(SpecArcadeDbValues.EXTERNAL_ID))
        .externalHash((String) fields.get(EXTERNAL_HASH))
        .fileName((String) fields.get(FILE_NAME))
        .location((String) fields.get(LOCATION))
        .updatedAt(updatedAt == null ? null : Instant.parse(updatedAt))
        .contentHash((String) fields.get(CONTENT_HASH))
        .inputFormat((String) fields.get(INPUT_FORMAT))
        .metadata((String) fields.get(METADATA))
        .build();
  }

  /** Decodes the optional last successful publication. */
  private Spec.Processed readProcessed(Map<?, ?> fields) {
    if (fields == null) {
      return null;
    }
    return Spec.Processed.builder()
        .contentHash((String) fields.get(CONTENT_HASH))
        .fileName((String) fields.get(FILE_NAME))
        .location((String) fields.get(LOCATION))
        .format((String) fields.get(FORMAT))
        .build();
  }

  /** Writes the full snapshot and its indexed lookup fields. */
  private void updateSnapshot(Spec spec, MutableDocument document) {
    updateMetadata(spec, document);
    document
        .set(SpecArcadeDbValues.EXTERNAL_ID, spec.getRemote().getExternalId())
        .set(SpecArcadeDbValues.IGNORED, spec.isIgnored())
        .set(SpecArcadeDbValues.DELETED, spec.isDeleted())
        .set(SpecArcadeDbValues.VECTOR_PROCESSING_QUEUED,
            Boolean.TRUE.equals(spec.getVectorProcessingQueued()))
        .set(SpecArcadeDbValues.VECTOR_PROCESSING_DONE,
            Boolean.TRUE.equals(spec.getVectorProcessingDone()));
  }

  /** Writes shared metadata and preserves explicit null composite values. */
  private void updateMetadata(Spec spec, MutableDocument document) {
    document
        .set(SpecArcadeDbValues.ID, spec.getId().toString())
        .set(SpecArcadeDbValues.REMOTE,
            spec.getRemote() == null ? null : remoteProperties(spec.getRemote()))
        .set(SpecArcadeDbValues.PROCESSED,
            spec.getProcessed() == null ? null : processedProperties(spec.getProcessed()));

    setOrRemove(document, SpecArcadeDbValues.SOURCE_ID, spec.getSourceId());
    setOrRemove(document, SpecArcadeDbValues.LAST_PROCESSING_EVENT, spec.getLastProcessingEvent());
    setOrRemove(document, SpecArcadeDbValues.LAST_PROCESSING_STATUS, spec.getLastProcessingStatus());
    setOrRemove(document, SpecArcadeDbValues.REVISION, spec.getRevision());
  }

  /** Encodes the populated fields of an upstream observation. */
  private Map<String, String> remoteProperties(Spec.Remote remote) {
    Map<String, String> properties = new LinkedHashMap<>();
    putIfPresent(properties, SpecArcadeDbValues.EXTERNAL_ID, remote.getExternalId());
    putIfPresent(properties, EXTERNAL_HASH, remote.getExternalHash());
    putIfPresent(properties, FILE_NAME, remote.getFileName());
    putIfPresent(properties, LOCATION, remote.getLocation());
    putIfPresent(properties, UPDATED_AT, remote.getUpdatedAt());
    putIfPresent(properties, CONTENT_HASH, remote.getContentHash());
    putIfPresent(properties, INPUT_FORMAT, remote.getInputFormat());
    putIfPresent(properties, METADATA, remote.getMetadata());
    return properties;
  }

  /** Encodes the populated fields of a publication. */
  private Map<String, String> processedProperties(Spec.Processed processed) {
    Map<String, String> properties = new LinkedHashMap<>();
    putIfPresent(properties, CONTENT_HASH, processed.getContentHash());
    putIfPresent(properties, FILE_NAME, processed.getFileName());
    putIfPresent(properties, LOCATION, processed.getLocation());
    putIfPresent(properties, FORMAT, processed.getFormat());
    return properties;
  }

  /** Adds a field to the encoded map when its value is present. */
  private void putIfPresent(Map<String, String> properties, String key, Object value) {
    if (value != null) {
      properties.put(key, value.toString());
    }
  }

  /** Stores a scalar value or removes the property when absent. */
  private void setOrRemove(MutableDocument document, String field, Object value) {
    if (value == null) {
      document.remove(field);
    } else {
      document.set(field, value instanceof Boolean ? value : value.toString());
    }
  }
}
