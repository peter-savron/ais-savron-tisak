package si.fri.ais.spec.integrations.local.mappers;

import com.arcadedb.database.MutableDocument;
import com.arcadedb.graph.MutableVertex;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.LinkedHashMap;
import java.util.Map;
import si.fri.ais.spec.core.models.Spec;
import si.fri.ais.spec.core.models.SpecDiff;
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
  }

  /** Copies sparse reverse metadata to a mutable vertex. The caller saves the vertex. */
  public void updateDiffVertex(SpecDiff diff, MutableVertex vertex) {
    updateMetadata(diff, vertex);
    setOrRemove(vertex, SpecArcadeDbValues.IGNORED, diff.getIgnored());
    setOrRemove(vertex, SpecArcadeDbValues.DELETED, diff.getDeleted());
  }

  /** Writes the full snapshot and its indexed lookup fields. */
  private void updateSnapshot(Spec spec, MutableDocument document) {
    updateMetadata(spec, document);
    document
        .set(SpecArcadeDbValues.EXTERNAL_ID, spec.getRemote().getExternalId())
        .set(SpecArcadeDbValues.IGNORED, spec.isIgnored())
        .set(SpecArcadeDbValues.DELETED, spec.isDeleted());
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
    setOrRemove(document, SpecArcadeDbValues.LAST_DIFF_ID, spec.getLastDiffId());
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
    putIfPresent(properties, SpecArcadeDbValues.REVISION, processed.getRevision());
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
