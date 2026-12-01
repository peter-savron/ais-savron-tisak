package si.fri.ais.spec.integrations.local.values;

import com.arcadedb.schema.DocumentType;
import com.arcadedb.schema.Schema;
import com.arcadedb.schema.Type;
import java.util.List;
import si.fri.ais.common.integration.local.arcadedb.models.ArcadeDbChangelog;
import si.fri.ais.common.integration.local.arcadedb.models.ArcadeDbVersion;

public final class SpecArcadeDbValues {
  public static final String SPEC_TYPE = "Spec";
  public static final String STAGE_TYPE = "SpecProcessingStage";
  public static final String DIFF_TYPE = "SpecDiff";

  public static final String LATEST_DIFF_EDGE = "SpecLatestDiff";
  public static final String PREVIOUS_DIFF_EDGE = "SpecPreviousDiff";
  public static final String PREVIOUS_SNAPSHOT = "previousSnapshot";

  public static final String ID = "id";
  public static final String SOURCE_ID = "sourceId";
  public static final String EXTERNAL_ID = "externalId";
  public static final String REMOTE = "remote";
  public static final String PROCESSED = "processed";
  public static final String LAST_PROCESSING_EVENT = "lastProcessingEvent";
  public static final String LAST_PROCESSING_STATUS = "lastProcessingStatus";
  public static final String REVISION = "revision";
  public static final String LAST_DIFF_ID = "lastDiffId";
  public static final String IGNORED = "ignored";
  public static final String DELETED = "deleted";
  public static final String VECTOR_PROCESSING_QUEUED = "vectorProcessingQueued";
  public static final String VECTOR_PROCESSING_DONE = "vectorProcessingDone";

  public static final List<ArcadeDbChangelog> SPEC_CHANGELOGS =
      List.of(
          new ArcadeDbChangelog(
              "Specs",
              new ArcadeDbVersion(1, 0, 0, null),
              "create-spec-schema",
              "Creates committed Specs, processing stages and reverse metadata history",
              database -> {
                Schema schema = database.getSchema();
                DocumentType spec = schema.getOrCreateVertexType(SPEC_TYPE);
                defineSnapshot(spec);
                spec.getOrCreateTypeIndex(Schema.INDEX_TYPE.LSM_TREE, true, SOURCE_ID, EXTERNAL_ID);
                spec.getOrCreateTypeIndex(
                    Schema.INDEX_TYPE.LSM_TREE, false, SOURCE_ID, LAST_PROCESSING_STATUS);

                DocumentType stage = schema.getOrCreateDocumentType(STAGE_TYPE);
                defineSnapshot(stage);
                stage.getOrCreateProperty(LAST_DIFF_ID, Type.STRING);
                stage.getOrCreateTypeIndex(Schema.INDEX_TYPE.LSM_TREE, false, SOURCE_ID);

                defineFields(schema.getOrCreateVertexType(DIFF_TYPE));
              },
              false),
          new ArcadeDbChangelog(
              "Specs",
              new ArcadeDbVersion(1, 1, 0, null),
              "add-spec-history-edges",
              "Creates edges for Spec history",
              database -> {
                Schema schema = database.getSchema();
                schema.getOrCreateEdgeType(LATEST_DIFF_EDGE);
                schema.getOrCreateEdgeType(PREVIOUS_DIFF_EDGE);
                schema.getType(DIFF_TYPE).getOrCreateProperty(PREVIOUS_SNAPSHOT, Type.MAP);
              },
              false),
          new ArcadeDbChangelog(
              "Specs",
              new ArcadeDbVersion(1, 2, 0, null),
              "add-spec-vector-processing-flags",
              "Adds vector processing flags to Spec snapshots",
              database -> {
                Schema schema = database.getSchema();
                for (String type : List.of(SPEC_TYPE, STAGE_TYPE)) {
                  DocumentType snapshot = schema.getType(type);
                  snapshot.getOrCreateProperty(VECTOR_PROCESSING_QUEUED, Type.BOOLEAN)
                      .setDefaultValue(false);
                  snapshot.getOrCreateProperty(VECTOR_PROCESSING_DONE, Type.BOOLEAN)
                      .setDefaultValue(false);
                }
              },
              false));

  private SpecArcadeDbValues() {}

  /** Applies constraints and defaults for complete snapshots. */
  private static void defineSnapshot(DocumentType documentType) {
    defineFields(documentType);
    for (String field :
        List.of(SOURCE_ID, LAST_PROCESSING_EVENT, LAST_PROCESSING_STATUS, EXTERNAL_ID)) {
      documentType.getOrCreateProperty(field, Type.STRING).setMandatory(true).setNotNull(true);
    }
    documentType.getOrCreateProperty(REMOTE, Type.MAP).setMandatory(true).setNotNull(true);
    documentType.getOrCreateProperty(IGNORED, Type.BOOLEAN).setDefaultValue(false);
    documentType.getOrCreateProperty(DELETED, Type.BOOLEAN).setDefaultValue(false);
  }

  /** Declares metadata fields shared by snapshots and reverse diffs. */
  private static void defineFields(DocumentType documentType) {
    documentType.getOrCreateProperty(ID, Type.STRING).setMandatory(true).setNotNull(true);
    for (String field :
        List.of(SOURCE_ID, LAST_PROCESSING_EVENT, LAST_PROCESSING_STATUS, REVISION)) {
      documentType.getOrCreateProperty(field, Type.STRING);
    }
    documentType.getOrCreateProperty(REMOTE, Type.MAP);
    documentType.getOrCreateProperty(PROCESSED, Type.MAP);
    documentType.getOrCreateProperty(IGNORED, Type.BOOLEAN);
    documentType.getOrCreateProperty(DELETED, Type.BOOLEAN);
    documentType.getOrCreateTypeIndex(Schema.INDEX_TYPE.LSM_TREE, true, ID);
  }
}
