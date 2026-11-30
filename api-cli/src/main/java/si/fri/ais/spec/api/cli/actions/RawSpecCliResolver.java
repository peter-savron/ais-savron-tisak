package si.fri.ais.spec.api.cli.actions;

import jakarta.enterprise.context.ApplicationScoped;
import java.io.UncheckedIOException;
import java.util.List;
import si.fri.ais.common.core.prompts.SelectionPrompt;
import si.fri.ais.spec.api.cli.exceptions.RawSpecCliException;
import si.fri.ais.spec.core.models.RawSpecRevision;
import si.fri.ais.spec.core.models.Spec;
import si.fri.ais.spec.core.models.SpecSourceContext;
import si.fri.ais.spec.core.ports.outgoing.RawSpecService;
import si.fri.ais.workspace.core.models.Workspace;
import si.fri.ais.workspace.core.models.WorkspaceContext;

import static si.fri.ais.spec.api.cli.exceptions.RawSpecCliException.Code.*;

@ApplicationScoped
public class RawSpecCliResolver {
    private static final String SELECT_PUBLICATION = "Select a publication:";
    private static final String REVISION_LABEL = "%d  %s";

    private final SpecSourceCliResolver resolver;
    private final RawSpecService rawSpecService;
    private final SelectionPrompt selectionPrompt;

    public RawSpecCliResolver(SpecSourceCliResolver resolver, RawSpecService rawSpecService,
                              SelectionPrompt selectionPrompt) {
        this.resolver = resolver;
        this.rawSpecService = rawSpecService;
        this.selectionPrompt = selectionPrompt;
    }

    boolean interactive(boolean noInteractive) {
        return resolver.interactive(noInteractive);
    }

    SpecSourceContext source(String user, String workspace, String name, boolean interactive) {
        Workspace selectedWorkspace = resolver.workspace(user, workspace, interactive);
        WorkspaceContext workspaceContext = new WorkspaceContext(selectedWorkspace.getOwnerId(), selectedWorkspace.getId());
        return resolver.context(workspaceContext,
                resolver.source(workspaceContext, name, interactive, SpecSourceCliResolver.Selection.ALL));
    }

    Spec publication(SpecSourceContext context, String locator, boolean interactive) {
        if (locator == null && !interactive || locator != null && locator.isBlank()) {
            throw new RawSpecCliException(LOCATOR_REQUIRED);
        }
        List<Spec> publications = rawSpecService.publications(context);
        if (locator != null) {
            return publications.stream().filter(spec -> locator.equals(spec.getRemote().getExternalId()))
                    .findFirst().orElseThrow(() -> new RawSpecCliException(PUBLICATION_UNAVAILABLE));
        }
        if (publications.isEmpty()) {
            throw new RawSpecCliException(NO_PUBLICATIONS);
        }
        return selectionPrompt.select(SELECT_PUBLICATION, publications, spec -> spec.getRemote().getExternalId());
    }

    List<RawSpecRevision> revisions(WorkspaceContext context, Spec spec) {
        try {
            return rawSpecService.getRevisions(context, spec.getId())
                    .orElseThrow(() -> new RawSpecCliException(PUBLICATION_UNAVAILABLE));
        } catch (UncheckedIOException failure) {
            throw new RawSpecCliException(HISTORY_READ_FAILED, failure);
        }
    }

    String revisionCursor(List<RawSpecRevision> revisions, String selector, boolean interactive, String prompt) {
        if (selector != null) {
            try {
                int number = Integer.parseInt(selector);
                if (number >= 1 && number <= revisions.size()) {
                    return revisions.get(number - 1).id();
                }
            } catch (NumberFormatException ignored) {
                return revisions.stream().map(RawSpecRevision::id).filter(selector::equals)
                        .findFirst().orElseThrow(() -> new RawSpecCliException(REVISION_UNAVAILABLE));
            }
            throw new RawSpecCliException(REVISION_UNAVAILABLE);
        }
        if (!interactive) {
            throw new RawSpecCliException(REVISION_REQUIRED);
        }
        if (revisions.isEmpty()) {
            throw new RawSpecCliException(REVISION_UNAVAILABLE);
        }
        return selectionPrompt.select(prompt, revisions,
                revision -> REVISION_LABEL.formatted(revisions.indexOf(revision) + 1, revision.publishedAt())).id();
    }
}
