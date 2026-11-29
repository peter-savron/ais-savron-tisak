package si.fri.ais.spec.core.models;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import lombok.Builder;

/**
 * Sparse, ordered line edits between two versions of a file. Lines are numbered from one. Unlisted
 * lines retain their text and relative order.
 *
 * @param beforeLineCount number of lines in the original file
 * @param afterLineCount number of lines in the revised file
 * @param edits changed lines in file order, including explicit pairs for corresponding rewrites
 */
@Builder
public record SpecContentDiff(
    @PositiveOrZero int beforeLineCount,
    @PositiveOrZero int afterLineCount,
    @NotNull List<@NotNull @Valid LineEdit> edits) {
  public SpecContentDiff {
    edits = edits == null ? null : Collections.unmodifiableList(new ArrayList<>(edits));
  }

  @AssertTrue(message = "Line edits must follow file order and line counts must match")
  public boolean hasConsistentEdits() {
    if (edits == null) return true;
    long consumedBefore = 0;
    long consumedAfter = 0;
    for (LineEdit edit : edits) {
      if (edit == null || (edit.before() == null && edit.after() == null)) return true;
      long gap =
          edit.before() != null
              ? edit.before().number() - consumedBefore - 1
              : edit.after().number() - consumedAfter - 1;
      if (gap < 0 || (edit.after() != null && edit.after().number() != consumedAfter + gap + 1)) {
        return false;
      }
      consumedBefore += gap + (edit.before() == null ? 0 : 1);
      consumedAfter += gap + (edit.after() == null ? 0 : 1);
    }
    return consumedBefore <= beforeLineCount
        && consumedAfter <= afterLineCount
        && beforeLineCount - consumedBefore == afterLineCount - consumedAfter;
  }

  /** Locate an original line in the revised file. A deleted line has no counterpart. */
  public OptionalInt lineAfter(int beforeLine) {
    return counterpart(beforeLine, true);
  }

  /** Locate a revised line in the original file. An inserted line has no counterpart. */
  public OptionalInt lineBefore(int afterLine) {
    return counterpart(afterLine, false);
  }

  private OptionalInt counterpart(int number, boolean forward) {
    Objects.checkIndex(number - 1, forward ? beforeLineCount : afterLineCount);
    int shift = 0;
    for (LineEdit edit : edits) {
      Line source = forward ? edit.before() : edit.after();
      Line target = forward ? edit.after() : edit.before();
      if (source == null) {
        if (number < (long) target.number() - shift) break;
        shift++;
      } else {
        if (number < source.number()) break;
        if (number == source.number()) {
          return target == null ? OptionalInt.empty() : OptionalInt.of(target.number());
        }
        if (target == null) shift--;
      }
    }
    return OptionalInt.of(number + shift);
  }

  /**
   * One edit. Supply only the revised line for an insertion, only the original for a deletion, or
   * both when the producer identifies a corresponding replacement.
   *
   * @param before original line, if present
   * @param after revised line, if present
   */
  @Builder
  public record LineEdit(@Valid Line before, @Valid Line after) {
    @AssertTrue(message = "A line edit must contain a changed line")
    public boolean containsChangedLine() {
      return before != null || after != null;
    }

    @AssertTrue(message = "Unchanged lines must be omitted")
    public boolean linesDiffer() {
      return before == null
          || after == null
          || before.text() == null
          || after.text() == null
          || !before.text().equals(after.text());
    }
  }

  /**
   * @param number one-based position within this version of the file
   * @param text exact text including its line ending, if present
   */
  @Builder
  public record Line(@Positive int number, @NotNull String text) {}
}
