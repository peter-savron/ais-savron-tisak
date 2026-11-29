package si.fri.ais.spec.integrations.local.impl;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.diff.DiffAlgorithm;
import org.eclipse.jgit.diff.Edit;
import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.diff.RawTextComparator;
import org.eclipse.jgit.lib.CommitBuilder;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;
import si.fri.ais.common.core.config.StorageConfig;
import si.fri.ais.common.integration.local.arcadedb.ArcadeDbChangelogRepository;
import si.fri.ais.spec.core.models.SpecContentDiff;
import si.fri.ais.spec.core.ports.outgoing.SpecRepository;
import si.fri.ais.spec.integrations.local.values.SpecArcadeDbValues;

/** Local storage foundation for the Spec repository. */
public abstract class SpecRepositoryLocalImpl implements SpecRepository {
  private static final String SPECS_DIRECTORY = "specs";

  private final ArcadeDbChangelogRepository changelogRepository;
  private final StorageConfig storageConfig;

  /** Supplies schema registration and access to the local data root. */
  protected SpecRepositoryLocalImpl(
      ArcadeDbChangelogRepository changelogRepository, StorageConfig storageConfig) {
    this.changelogRepository = changelogRepository;
    this.storageConfig = storageConfig;
  }

  /** Applies the changelogs for Specs, stages and reverse metadata history. */
  @PostConstruct
  void init() {
    changelogRepository.runChangelogs(SpecArcadeDbValues.SPEC_CHANGELOGS);
  }

  /** Opens the managed source repository. The caller must close the returned handle. */
  private Git openSourceGit(UUID workspaceId, UUID sourceId) throws IOException {
    Path workspace = storageConfig.dataPath().toRealPath().resolve(workspaceId.toString());
    Path specs = workspace.resolve(SPECS_DIRECTORY);
    Path source = specs.resolve(sourceId.toString());
    if (!Files.isDirectory(workspace, NOFOLLOW_LINKS)
        || !Files.isDirectory(specs, NOFOLLOW_LINKS)
        || !Files.isDirectory(source, NOFOLLOW_LINKS)
        || !Files.isDirectory(source.resolve(Constants.DOT_GIT), NOFOLLOW_LINKS)) {
      throw new IOException("Source Git directory unavailable: " + source);
    }
    return Git.open(source.toFile());
  }

  /** Stages a new or modified managed file from the working tree. */
  private void stageFile(Git git, String fileName) throws IOException, GitAPIException {
    Path file = managedFile(git, fileName);
    if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) {
      throw new IOException("Managed file is not a regular file: " + file);
    }
    if (git.add().addFilepattern(fileName).call().getEntry(fileName) == null) {
      throw new IOException("Managed file was not added to the Git index: " + file);
    }
  }

  /** Removes a managed file and stages its deletion. An already absent file can be retried. */
  private void stageDeletion(Git git, String fileName) throws IOException, GitAPIException {
    Path file = managedFile(git, fileName);
    if (!Files.notExists(file, NOFOLLOW_LINKS) && !Files.isRegularFile(file, NOFOLLOW_LINKS)) {
      throw new IOException("Managed file is not a regular file: " + file);
    }
    Files.deleteIfExists(file);
    git.add().setUpdate(true).addFilepattern(fileName).call();
  }

  /** Resolves a single managed filename within the working tree. */
  private Path managedFile(Git git, String fileName) throws IOException {
    Path file = Path.of(fileName);
    if (file.isAbsolute() || fileName.isBlank() || file.getNameCount() != 1
        || !fileName.equals(file.normalize().toString())
        || "..".equals(fileName) || Constants.DOT_GIT.equalsIgnoreCase(fileName)) {
      throw new IOException("Invalid managed filename: " + fileName);
    }
    return git.getRepository().getWorkTree().toPath().resolve(file);
  }

  /** Finds a committed file by its exact tree path. A missing path returns an empty result. */
  private Optional<ObjectLoader> findBlob(Git git, ObjectId commitId, String relativePath)
      throws IOException {
    try (RevWalk revisions = new RevWalk(git.getRepository());
        TreeWalk entry = TreeWalk.forPath(
            git.getRepository(), relativePath, revisions.parseCommit(commitId).getTree())) {
      return entry == null
          ? Optional.empty()
          : Optional.of(git.getRepository().open(entry.getObjectId(0), Constants.OBJ_BLOB));
    }
  }

  /** Compares two committed UTF-8 files. An absent path on either side represents an empty file. */
  private SpecContentDiff diffFile(
      Git git, ObjectId beforeCommit, String beforePath, ObjectId afterCommit, String afterPath)
      throws IOException {
    RawText before = readText(git, beforeCommit, beforePath);
    RawText after = readText(git, afterCommit, afterPath);
    List<SpecContentDiff.LineEdit> lineEdits = new ArrayList<>();
    for (Edit edit : DiffAlgorithm.getAlgorithm(DiffAlgorithm.SupportedAlgorithm.HISTOGRAM)
        .diff(RawTextComparator.DEFAULT, before, after)) {
      int beforeIndex = edit.getBeginA();
      int afterIndex = edit.getBeginB();
      while (beforeIndex < edit.getEndA() || afterIndex < edit.getEndB()) {
        SpecContentDiff.Line beforeLine =
            beforeIndex < edit.getEndA() ? line(before, beforeIndex++) : null;
        SpecContentDiff.Line afterLine =
            afterIndex < edit.getEndB() ? line(after, afterIndex++) : null;
        if (beforeLine == null || afterLine == null || !beforeLine.text().equals(afterLine.text())) {
          lineEdits.add(SpecContentDiff.LineEdit.builder().before(beforeLine).after(afterLine).build());
        }
      }
    }
    return SpecContentDiff.builder()
        .beforeLineCount(before.size())
        .afterLineCount(after.size())
        .edits(lineEdits)
        .build();
  }

  /** Reads one committed blob as line-oriented text for diff computation. */
  private RawText readText(Git git, ObjectId commitId, String relativePath) throws IOException {
    Optional<ObjectLoader> blob = findBlob(git, commitId, relativePath);
    return blob.isEmpty() ? RawText.EMPTY_TEXT : new RawText(blob.orElseThrow().getBytes());
  }

  /** Converts a Git line to a one-based line while preserving its original delimiter. */
  private SpecContentDiff.Line line(RawText text, int index) {
    return SpecContentDiff.Line.builder()
        .number(index + 1)
        .text(text.getString(index, index + 1, false))
        .build();
  }

  /**
   * Commits the current Git index as a candidate without advancing the working branch.
   * The caller owns writer serialization and eventual publication of the returned commit.
   *
   * @param parentId preceding commit, or null for the first commit
   */
  private ObjectId commitStagedChanges(
      Git git, ObjectId parentId, PersonIdent identity, String message) throws IOException {
    CommitBuilder commit = new CommitBuilder();
    if (parentId != null) {
      commit.setParentId(parentId);
    }
    commit.setAuthor(identity);
    commit.setCommitter(identity);
    commit.setMessage(message);
    try (ObjectInserter inserter = git.getRepository().newObjectInserter()) {
      commit.setTreeId(git.getRepository().readDirCache().writeTree(inserter));
      ObjectId commitId = inserter.insert(commit);
      inserter.flush();
      return commitId;
    }
  }
}
