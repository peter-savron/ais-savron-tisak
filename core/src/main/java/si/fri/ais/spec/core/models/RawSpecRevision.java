package si.fri.ais.spec.core.models;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;

import java.time.Instant;

/**
 * A published version of a Spec.
 *
 * @param id opaque history cursor containing the Git commit ID, accepted by diff for this Spec
 * @param publishedAt time when this version was published
 */
@Builder
public record RawSpecRevision(@NotBlank String id, @NotNull Instant publishedAt) {}
