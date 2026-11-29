---
name: jgit
description: Initialize local Git repositories, create commits, and inspect staged, unstaged, or committed changes in Java using Eclipse JGit.
---

# JGit

Open an existing working-tree repository with `Git.open(File)` and close it with try-with-resources. Create a fresh command object for each invocation.

## Initialize a local repository

Start with `Git.init()`. Set the target working-tree directory with `InitCommand.setDirectory(File)`. If the application requires a specific initial branch name, set it with `setInitialBranch(String)`. Call `call()` to create the repository and its `.git` directory, then manage the returned `Git` instance with try-with-resources. Stage the intended files and follow the steps below to create the first commit.

[JGit InitCommand](https://download.eclipse.org/jgit/site/6.4.0.202211300538-r/apidocs/org/eclipse/jgit/api/InitCommand.html)

## Create a commit

1. Inspect `Git.status().call()`. A regular commit includes everything already staged, so check for unrelated staged changes.
2. Start an `AddCommand` with `git.add()`. For new or modified files, register each intended path with `addFilepattern`, then invoke `call()` once to stage them. Use paths relative to the repository root with forward slashes. To stage tracked deletions, use `setUpdate(true)` on an add command with the intended paths and invoke `call()`. Update mode only affects tracked files.
3. Review the staged changes with `git.diff().setCached(true).call()`. Run `Git.commit()` with `setMessage` and invoke `call()`. Set author and committer identities explicitly when the application requires them. The returned `RevCommit` provides the local commit ID.
4. Use `CommitCommand.setAll(true)` when the commit should automatically stage tracked modifications and deletions across the working tree. Stage new files explicitly.

[JGit AddCommand](https://download.eclipse.org/jgit/site/6.4.0.202211300538-r/apidocs/org/eclipse/jgit/api/AddCommand.html) · [JGit CommitCommand](https://download.eclipse.org/jgit/site/6.4.0.202211300538-r/apidocs/org/eclipse/jgit/api/CommitCommand.html)

## Read a diff

- **Unstaged changes.** Call `Git.diff()` with its default settings to compare the index with the working tree. Use status to list untracked files.
- **Staged changes.** Set `DiffCommand.setCached(true)` to compare HEAD with the index. Before the first commit, the old side is an empty tree.
- **Committed changes.** Resolve the revisions and parse each with `RevWalk.parseCommit` to obtain its tree. Set the repository on a `DiffFormatter` and pass the old tree first and the new tree second. To inspect what a commit introduced, compare it with its parent. Choose a parent explicitly for a merge commit. For a root commit, pass a null old tree to the `RevTree` overload.

Read the change type and old and new paths from each `DiffEntry`. Set a path filter with `PathFilter.create` to limit the comparison to a repository-relative path. For patch text, supply an output stream to `DiffCommand` or call `DiffFormatter.format` and flush the formatter. For structured line edits in a committed diff, scan the trees with `DiffFormatter.scan` and call `toFileHeader` and then `FileHeader.toEditList`. Close any formatter and revision walker you open.

[JGit DiffCommand](https://download.eclipse.org/jgit/site/6.4.0.202211300538-r/apidocs/org/eclipse/jgit/api/DiffCommand.html) · [JGit DiffFormatter](https://download.eclipse.org/jgit/site/6.4.0.202211300538-r/apidocs/org/eclipse/jgit/diff/DiffFormatter.html)
