package si.fri.ais.spec.api.cli;

import jakarta.enterprise.context.ApplicationScoped;
import java.io.PrintWriter;
import java.util.List;
import si.fri.ais.spec.core.models.RawSpecRevision;
import si.fri.ais.spec.core.models.Spec;
import si.fri.ais.spec.core.models.SpecDiff;

@ApplicationScoped
public class RawSpecCliVisualization {
    private static final String FIELD = "%s: %s%n";
    private static final String LOCATOR = "Locator";
    private static final String EVENT = "Processing event";
    private static final String STATUS = "Processing status";
    private static final String STALE = "Potentially stale";
    private static final String FILENAME = "Upstream filename";
    private static final String LOCATION = "Upstream location";
    private static final String UPDATED = "Upstream modified at";
    private static final String EXTERNAL_HASH = "Upstream reported hash";
    private static final String INPUT_HASH = "Upstream content hash";
    private static final String INPUT_FORMAT = "Upstream format";
    private static final String METADATA = "Upstream description";
    private static final String OUTPUT_HASH = "Published content hash";
    private static final String OUTPUT_FORMAT = "Published format";
    private static final String IGNORED = "Ignored";
    private static final String DELETED = "Deleted";
    private static final String CONTENT = "Published text:";
    private static final String REVISION = "%d  %s  %s%n";

    public void summary(PrintWriter out, Spec spec) {
        field(out, LOCATOR, spec.getRemote().getExternalId());
        field(out, EVENT, spec.getLastProcessingEvent());
        field(out, STATUS, spec.getLastProcessingStatus());
        freshness(out, spec);
        out.println();
    }

    public void publication(PrintWriter out, Spec spec) {
        summary(out, spec);
        provenance(out, spec.getRemote());
        processed(out, spec.getProcessed());
        out.println();
        out.println(CONTENT);
    }

    public void freshness(PrintWriter out, Spec spec) {
        field(out, STALE, spec.isPotentiallyStale());
    }

    public void history(PrintWriter out, List<RawSpecRevision> revisions) {
        for (int index = 0; index < revisions.size(); index++) {
            RawSpecRevision revision = revisions.get(index);
            out.printf(REVISION, index + 1, revision.publishedAt(), revision.id());
        }
    }

    public void diff(PrintWriter out, SpecDiff specDiff) {
        remote(out, specDiff.getRemote());
        processed(out, specDiff.getProcessed());
        field(out, EVENT, specDiff.getLastProcessingEvent());
        field(out, STATUS, specDiff.getLastProcessingStatus());
        field(out, IGNORED, specDiff.getIgnored());
        field(out, DELETED, specDiff.getDeleted());
    }

    private void remote(PrintWriter out, Spec.Remote remote) {
        if (remote == null) {
            return;
        }
        field(out, LOCATOR, remote.getExternalId());
        provenance(out, remote);
    }

    private void provenance(PrintWriter out, Spec.Remote remote) {
        field(out, FILENAME, remote.getFileName());
        field(out, LOCATION, remote.getLocation());
        field(out, UPDATED, remote.getUpdatedAt());
        field(out, EXTERNAL_HASH, remote.getExternalHash());
        field(out, INPUT_HASH, remote.getContentHash());
        field(out, INPUT_FORMAT, remote.getInputFormat());
        field(out, METADATA, remote.getMetadata());
    }

    private void processed(PrintWriter out, Spec.Processed processed) {
        if (processed == null) {
            return;
        }
        field(out, OUTPUT_HASH, processed.getContentHash());
        field(out, OUTPUT_FORMAT, processed.getFormat());
    }

    private void field(PrintWriter out, String label, Object value) {
        if (value != null) {
            out.printf(FIELD, label, value);
        }
    }
}
