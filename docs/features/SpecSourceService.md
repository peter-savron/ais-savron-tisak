# SpecSourceService

SpecSourceService manages workspace-scoped [SpecSources](Spec.md#specsource) and synchronizes their upstream items. It checks the acting user's workspace ownership before accessing a source. [RawSpecService](RawSpecService.md) serves committed publications.

## Core models

### SpecSyncEvent

| Field | Meaning |
| --- | --- |
| `specSourceId` | Source being scanned. |
| `cursor` | Required opaque cursor for the returned batch. |
| `hasNext` | Whether another batch follows. |
| `nextCursor` | Continuation cursor, present exactly when `hasNext` is true. |
| `changes` | Ordered list of upstream changes. Can be empty. |

### SpecSyncEvent.Change

| Field | Meaning |
| --- | --- |
| `event` | Provider change, normally `NEW`, `UPDATED`, `MOVED` or `DELETED`. |
| `externalId` | Source-scoped item key. Required except for moves. |
| `externalHash` | Upstream hash, when available. |
| `movedFrom` | Previous key. Required for moves. |
| `movedTo` | Destination key. Required for moves. |
| `updatedAt` | Upstream modification time, when available. |

### SpecSyncResult

| Field | Meaning |
| --- | --- |
| `specSourceId` | Synchronized source UUID. |
| `specSourceName` | Source name. |
| `specSourceRoot` | Configured source root. |
| `status` | Aggregate outcome. `FAILURE` and `PARTIAL_FAILURE` stop batch iteration. `SUCCESS_UNRESOLVED` and `SUCCESS` allow it to continue. |
| `changes` | Item outcomes for the attempted batch or retry. |

### SpecSyncResult.Change

| Field | Meaning |
| --- | --- |
| `event` | Reconciled Spec processing event. |
| `outcome` | `SUCCESS`, `ERROR` or `UNPROCESSABLE`. |
| `specId` | Stable Spec UUID. |
| `filename` | Observed filename, falling back to the external ID. |
| `locator` | Observed location, falling back to the external ID. |

## Operations

| Operation | Behavior |
| --- | --- |
| List types or describe a type | Return registered provider type names or the selected provider's configuration guide. These operations need no workspace or source. |
| Create, get, list, update or delete sources | Apply the [source management rules](Spec.md#specsource-management). |
| Sync source | Discover and reconcile batches in order. Return one result per attempted batch. If discovery throws, add a `FAILURE` result with no changes and stop. |
| Handle unprocessed | Retry committed `UNPROCESSABLE` items, including ignored items, without discovery. |
| Recover failures | Retry existing stages without discovery. Core skips staged deletion events during retries. |
| List source items | Return committed non-ignored item snapshots, including retired items. Return an empty list for an inaccessible or missing source. |

The [spec-source CLI](../api/cli/SpecSource.md) describes the command interface.

## Removal and visibility

A provider reports confirmed removal through a deletion event. Core stages a soft deletion and keeps the Spec identity available for reconciliation. Ordinary publication reads hide retired items after commit. Source-wide teardown uses the [source repository](#source-deletion).

## Reads and writes during sync

Sync and both retry operations require an `ACTIVE` source and reject other source statuses as busy. Core reads the source, updates it to `SYNCING`, and attempts to restore `ACTIVE` on completion or when the operation throws. Core performs the status read and update as separate calls. Source updates and deletion delegate to repository methods. The source repository's write contract serializes updates with sync item writes and rejects deletion when another operation holds the source claim.

Ordinary Spec reads use committed snapshots. The repository contract derives each returned Spec's `potentiallyStale` flag from source status in the same snapshot. A SpecSource is potentially stale when its status is `SYNCING`. The list APIs return lists of models, so an empty list carries no freshness flag.

## Source deletion

Core resolves the source through the acting user's workspace and calls the source repository's delete operation. The [ArcadeDB storage contract](../integrations/arcadedb/Spec.md) describes the planned cleanup phases. The core service does not drive those phases.

## Sync

Sync refuses to start discovery when any stage already exists for the source and reports `UNCOMMITTED_WORK`. Initial discovery starts with a null cursor. A failed batch can be discovered again with its original input cursor under the [provider replay contract](Spec.md#specprovider). After successful batch processing, store the batch's `cursor` in `lastSyncCursor`. Use `nextCursor` for the next batch when `hasNext` is true. After the final batch, use its `cursor` to begin the next sync. A failure stops subsequent discovery. Batches that completed earlier are independent of a later discovery error.

The current service starts each sync with null and passes the returned batch's `cursor` to continuation calls. The cursor contract above describes the required behavior.

For each batch, core loads a compact [identifier index](Spec.md#specidentifiers) and resolves item candidates using the [reconciliation rules](Spec.md#synchronizing-specs). Content is read and converted one item at a time. Core passes a stable input path and a temporary output stream to the [DocumentProcessor](DocumentProcessor.md). Processing outcomes are collected per item. The result mapper reports `FAILURE` when all reported changes are errors, `PARTIAL_FAILURE` for mixed outcomes with errors, and `SUCCESS_UNRESOLVED` for conversion failures without errors. Other outcomes aggregate to `SUCCESS`. Commit checks can turn an otherwise successful result into a failure.

### Commit and recovery

The repository contract promotes eligible stages and their normalized content as one snapshot and retains outstanding stages on a rejected commit. Ordinary publication queries keep serving the preceding committed data until promotion. See [SpecProcessingStage](Spec.md#specprocessingstage) and the [workspace file contract](../integrations/filesystem/RawSpec.md).

In the current core, the synchronizer returns without calling `commitSnapshot` whenever any stage remains. This includes successful stages as well as failed or pending ones, so a batch or retry that leaves stages reports a failure even when item processing succeeded. Subsequent discovery is blocked by those stages. Recovery re-reads the staged candidates and uses the same commit check. The hash comparison uses the candidate's recorded input hash, which can already have been updated by a prior conversion attempt.
