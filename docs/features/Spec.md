# Spec

A [workspace](Workspace.md) uses a SpecSource to select upstream items. Each Spec records a stable local identity, the latest recorded upstream observation and the metadata of its last successful normalized publication. [RawSpecService](RawSpecService.md) reads publications and history.

## Core models

### SpecSource

| Field | Meaning |
| --- | --- |
| `id` | Source UUID assigned at creation. |
| `workspaceId` | Owning workspace UUID. |
| `name` | Stable source name. The repository contract requires uniqueness within the workspace. |
| `lastSyncCursor` | Provider batch cursor recorded after a successful batch. Initially unset. |
| `status` | `ACTIVE`, `SYNCING` or `MARKED_FOR_DELETION`. See [source lifecycle](SpecSourceService.md#reads-and-writes-during-sync). |
| `type` | Case-sensitive provider identifier. |
| `root` | Required upstream location in the provider's syntax. |
| `partition` | Optional selector within the root, exposed as the subfolder in source commands. |
| `selectionRules` | Provider-specific list of rules. The list is required and entries must be nonblank. |

### Spec

| Field | Meaning |
| --- | --- |
| `id` | Stable UUID assigned when core first records an item. |
| `sourceId` | Source UUID that scopes upstream lookup. |
| `remote` | Latest upstream observation and fetched input metadata. |
| `processed` | Last successful normalized publication metadata, absent before first publication. |
| `lastProcessingEvent` | `NEW`, `UPDATED`, `MOVED`, `REINTEGRATED`, `DELETED` or `NO_CHANGE`. |
| `lastProcessingStatus` | `PENDING` for staged work, `DONE` for successful processing, reuse or deletion, `FAILED` for read or other processing errors, or `UNPROCESSABLE` for a document conversion failure. |
| `revision` | Opaque source snapshot revision assigned by the repository on commit. |
| `lastDiffId` | Latest reverse metadata diff UUID, if history exists. |
| `potentiallyStale` | Read-time flag derived from source status. |
| `ignored` | Defaults to false. Ordinary item and publication queries hide ignored records. Sync preserves the flag. |
| `deleted` | Defaults to false. A deletion event retires the publication from ordinary reads once committed. |

### Spec.Remote

| Field | Meaning |
| --- | --- |
| `externalId` | Required nonblank provider lookup key within the source. |
| `externalHash` | Upstream discovery hash, when available. |
| `fileName` | Upstream display filename, when available. |
| `location` | Upstream address, when available. |
| `updatedAt` | Upstream modification time, when available. |
| `contentHash` | SHA-256 of the retrieved bytes. |
| `inputFormat` | Upstream input format, when available. |
| `metadata` | Optional description. New items resolved from additions or updates initialize it to the external ID. |

### Spec.Processed

| Field | Meaning |
| --- | --- |
| `contentHash` | SHA-256 of the normalized output bytes. |
| `fileName` | Managed filename recorded by storage. |
| `location` | Managed location recorded by storage. |
| `format` | MIME type returned by the [DocumentProcessor](DocumentProcessor.md). |
| `revision` | Revision of the last successful publication. The repository retains it when a later commit leaves the publication unchanged. |

### SpecIdentifiers

A compact source-scoped projection used for reconciliation.

| Field | Meaning |
| --- | --- |
| `id` | Stable Spec UUID. |
| `externalId` | Provider lookup key. |
| `hash` | Last recorded retrieved-content hash, when available. |
| `externalHash` | Last recorded discovery hash, when available. |

### SpecProcessingStage

| Field | Meaning |
| --- | --- |
| Inherited Spec fields | Complete candidate snapshot for the same stable item. Its revision stays null until commit. |

Core maps a Spec to a stage before processing. `getStage` returns only a stored stage, if present. `stage` upserts by Spec UUID. Ordinary readers see the committed Spec until commit. The repository commit contract accepts stages in `DONE` or `UNPROCESSABLE` and rejects pending or failed stages. See the [current sync limitation](SpecSourceService.md#commit-and-recovery).

### SpecDiff

SpecDiff extends Spec. The commit mapper compares the final candidate against the preceding committed Spec. Simple fields record their previous value only when changed; unchanged fields are null. `remote` and `processed` are present when they existed before the commit, and their simple fields are null when unchanged. A null composite means it was absent before the commit.

| Field | Meaning |
| --- | --- |
| ID | Unique history entry ID. |
| Last diff ID | Link to the item's preceding entry, if present. |
| Source ID | Previous source UUID when changed. |
| Remote | Sparse previous upstream values; null means the object was absent. |
| Processed | Sparse previous publication values; null means the object was absent. |
| Last processing event | Previous event when changed. |
| Last processing status | Previous status when changed. |
| Revision | Previous snapshot revision when changed. |
| Ignored | Previous visibility flag when changed, including false. |
| Deleted | Previous retirement flag when changed, including false. |

The initial commit creates the Spec. Subsequent commits link each promoted Spec to its new diff and consume its stage atomically. A rejected commit keeps the stage available for retry. See the [storage contract](../integrations/arcadedb/Spec.md).

### SpecContentDiff

This standalone model supports line mapping. RawSpecService revision comparison returns metadata through [SpecDiff](#specdiff).

| Field | Meaning |
| --- | --- |
| Before line count | Number of lines in the original file. An empty file has zero lines. |
| After line count | Number of lines in the revised file. |
| Edits | Ordered changed lines. Each side records a one-based line number and exact text, including its line ending when present. |

An insertion supplies the after side, a deletion supplies the before side, and an explicitly matched rewrite supplies both. Unchanged lines are implicit. For example, inserting a new first line shifts original line 1 to revised line 2. `lineAfter(1)` then returns 2 and `lineBefore(2)` returns 1. Deleted and inserted lines have no counterpart in the opposite version. Out-of-range line numbers raise an index error.

## SpecSource management

Source operations verify workspace ownership. A source in another user's workspace has the same lookup outcome as a missing source.

| Operation | Behavior |
| --- | --- |
| Create | Verify that the [user](User.md) exists and owns the supplied workspace. Assign an ID and `ACTIVE` status, validate the proposed configuration with its provider and persist it. |
| Get | Return the source by ID within the authorized workspace, or an empty result. |
| List | Return the sources of the authorized workspace. |
| Update | Apply supplied root, subfolder and selection-rule changes. An explicit clear removes the subfolder. Validate the resulting configuration before saving it. The name and provider type stay fixed. |
| Delete | Resolve the source in the authorized workspace and delegate removal to the [source repository](SpecSourceService.md#source-deletion). |

## Synchronizing Specs

Each [discovery batch](SpecSourceService.md#specsyncevent) is reconciled against a source-scoped index of stored Spec identifiers. Core handles moves first, then additions and updates, then deletions.

- For an explicit move, look up both endpoints. Reuse the destination Spec if one exists and stage retirement of the previous Spec when both exist. Otherwise reuse the previous Spec or allocate a new one at the destination.
- For an addition or update, match by external ID first. An update with no key match can reuse the Spec with a unique matching external hash as an inferred move. If there is no match, allocate a new Spec. A matched retired item is eligible for reintegration.
- For a deletion, stage the matching Spec as deleted with event `DELETED` and processing status `DONE`. An unknown key produces no change. Core performs this lookup against the batch's initial identifier index and does not independently guard against overlapping deletion and update events.

Read candidates using their external ID. The observed modification time is discovery metadata. The provider returns the latest available version, which may have changed since discovery. A missing read or read exception reports `FAILED`. Core compares the fetched bytes' SHA-256 with the recorded remote content hash. An equal hash produces `NO_CHANGE` and `DONE`, reusing existing publication metadata. Otherwise core records the new hash, converts the file, and stages the normalized content and its metadata. A conversion exception records `UNPROCESSABLE`. See [commit and recovery](SpecSourceService.md#commit-and-recovery) for how staged results affect ordinary reads.

## SpecProvider

Providers interpret source configuration and read upstream without modifying it. Register each provider as a CDI bean with an explicit `@Named` value matching its source type. Core resolves the provider by that name.

| Operation | Provider contract |
| --- | --- |
| `describeConfiguration()` | Return a nonempty Markdown guide covering root and subfolder syntax, selection rules and a configuration example. It is available before source creation and without an upstream connection. |
| `validate(source)` | Validate root, partition and selection rules. Report configuration violations with field paths and reasons. |
| `discover(source, cursor)` | Return one [batch of changes](SpecSourceService.md#specsyncevent). Repeating the latest successfully processed input cursor returns the same ordered changes and cursor fields, even if upstream changes in the meantime. Report deletion only on confirmed absence. Raise `DISCOVERY_FAILED` when discovery cannot be completed. |
| `read(source, externalId, updatedAt)` | Return a stable handle to the latest available version of the item. The supplied modification time is a discovery observation. A newer version is eligible for reading, and repeated reads can return different versions. Return null for absence and throw a reason-coded read exception on failure. Core closes the handle. |

For a given source, start discovery with a null cursor. After the first successful call, the supported inputs are the cursor supplied to the last successful call, to replay it, and the cursor designated by that result for the next call, to advance. The replay input can be null for the first batch. Once discovery advances, older inputs are outside the replay window. Reads are independent of this discovery cursor window.

See the [LOCAL_FILES integration](../integrations/filesystem/LocalFiles.md) and the [post-MVP sync and history proposal](../todo/SpecSource.md).
