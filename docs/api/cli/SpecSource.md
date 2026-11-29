# SpecSource CLI

The `spec-source` command group manages a workspace’s configured [SpecSource](../../features/Spec.md#specsource). The commands use [SpecSourceService](../../features/SpecSourceService.md#operations). A source name identifies one source within the selected workspace.

## Provider discovery

These commands are available without a login, session, or workspace.

| Command | Behavior |
| --- | --- |
| `spec-source list-providers` | Prints the available provider types, one per line. The list is empty when no providers are configured. |
| `spec-source describe-provider [--type <spec-type>] [-I]` | Prints the selected provider's configuration guidance. Use the exact type shown by `list-providers`, such as `LOCAL_FILES`. When the type is omitted in an interactive terminal, select from the available providers. With `-I`, `--no-interactive`, or no interactive terminal, supply `--type`. A blank or unknown type is an error. |

## Workspace actions

| Option | Behavior |
| --- | --- |
| `-u`, `--user <name>` | Selects the logged-in acting user for this invocation. |
| `-w`, `--workspace <name>` | Selects one of the acting user’s workspaces. |
| `-n`, `--name <name>` | Supplies the new spec name on create or selects an existing spec on get, update, delete or sync. |
| `-I`, `--no-interactive` | Skips prompts. Required inputs must resolve from options or applicable defaults. Available on every workspace action except delete. |

Resolve the user first, then the workspace, then the spec. Explicit options take precedence over [session defaults](Session.md#common-session-lookup). If a usable session supplies no workspace, offer an interactive workspace selector or require `--workspace` in noninteractive mode. Validate workspace access for the resolved user. Pass UUIDs internally and use names in prompts, results and errors.

| Command | Behavior |
| --- | --- |
| `spec-source create` | Accepts `--name`, `--type <spec-type>`, `--root <value>` and optional `--subfolder <selector>`. Default the type to LOCAL_FILES. Prompt for a missing name or root and offer an optional subfolder for providers that support it. In noninteractive mode require name and root. Report the created spec name and root returned by the source type. |
| `spec-source update` | Select by name. Accept `--root <value>`, `--subfolder <selector>` or `--clear-subfolder`. The last two options are mutually exclusive. Preserve omitted fields. With no edit options, prompt using current values and offer an explicit choice to clear a configured or provider-supported subfolder. In noninteractive mode require a name and an edit option. Read the saved source and report its root and subfolder. |
| `spec-source delete` | Select by name. Following the [Workspace CLI](Workspace.md), show the workspace and spec names in a hidden-input password prompt, or accept `-p` / `--password <password>`. Verify the acting user’s password before starting or resuming deletion. Report success after all cleanup phases complete. If cleanup stops, identify the marked spec and tell the user to retry the same command. |
| `spec-source get` | Display the selected source’s name, workspace, lifecycle status, type, root returned by the source type, optional subfolder and applicable selection rules. |
| `spec-source list` | List sources in the selected workspace by name, type and lifecycle status, including those awaiting deletion. An empty workspace produces an empty result. |
| `spec-source sync` | Select one active source and invoke sync. Show the last saved cursor, the number of reported changes per event across all batches, and each batch outcome. Display `(unavailable)` when there is no saved cursor and omit events with zero changes. Use `--show-files NEW,UPDATED` to include available filenames and their outcomes for those events. Other supported events are `MOVED`, `REINTEGRATED`, `DELETED` and `NO_CHANGE`. The [sync results](../../features/SpecSourceService.md#specsyncresult) provide the changes and outcomes. A discovery failure is represented by a failed batch result with no item changes. A failed or partially failed batch produces a nonzero exit code. |

For get, update, delete and sync, prompt for a missing source name in interactive mode. Offer active sources for update and sync, active and deletion-marked sources for delete, and all sources for get. Get and list include sources in every status and display the `potentiallyStale` flag. A write targeting a SYNCING source reports that a sync is in progress. Reject an inaccessible or unknown explicit selector. Cancelling a prompt abandons the action.

For flags and prompts alike, pass the root and optional subfolder to core exactly as supplied. The selected provider parses and validates both strings. The CLI shows guidance for each invalid field. LOCAL_FILES accepts a directory path such as `/work/repo`. Relative paths are resolved from the process working directory. Put the full directory path in `--root` and leave the subfolder unset. The provider scans regular files recursively and skips symbolic links. Changing the root can make an existing locator point to different content. The update result shows both roots when the root changes.

Published text and its revisions use the [spec-raw command group](SpecRaw.md). The name `spec-graph` is reserved for future knowledge-graph operations.
