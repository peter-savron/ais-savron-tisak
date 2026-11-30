---
name: storage-local
description: Implement or troubleshoot ArcadeDB and filesystem storage in this project's local integration module.
---

# ArcadeDB

## Transactions

Wrap record writes in `database.transaction(() -> { ... })`, including deletes and
updates. Keep the transaction open through result consumption
and closure for write commands. Ordinary read queries run without explicit locks.
Stage files under an item-specific lock only. Do not acquire a source-wide or type-wide lock
while staging an item. Coordinate snapshot publication with writes to the items it consumes.

## Repository implementation

Initial implementation should not have the least amount of error handling and locking possible. Use try catch blocks
only to map checked exceptions.
Each action that has to be done must be implemented as a separate method on either a mapper or an internal private
method which explicitly states what it does. Never create more objects than what is needed.

## Schema initialization

Run each repository's ArcadeDB changelogs from its own `@PostConstruct` method.
Never create Documents, Vertices or Edges that were not specified by the master.

## Queries

Keep repository SQL statements, read queries, and query-specific constants in an injected
feature-specific query class. Let the repository own write transactions.
Consume and close result sets in the query class. If a write requires an explicit lock, call
the query class's lock command from inside the repository's write transaction.

## Feature boundaries

Keep all domain decisions and model updates in core. Persist the domain values supplied by core.
Never call setters on core models in the storage integration, including in repositories and mappers.
When mapping a database record to a core model, populate the model and its nested objects through their builders.

Keep repository operations within the schema owned by their feature. If an
operation appears to need to read or modify another feature's schema, ask the
Master whether to proceed before adding that access.
Keep lifecycle operations that coordinate multiple repository ports in the core service.
Implement lifecycle claims in the repository and expose their scope through its port.
Core services can run a lifecycle operation inside that scope without owning a lock.

## Removal of unnecessary fields

If you did a bad job at implementing models, you will be ordered by the Master to remove some fields. You should remove
from the code any usage of those fields, unless the Master explicitly orders to account for backwards compatibility.
Your implemntations are messy and need to be cleaned up. They do not need to have dead code and backward compatibility
logic from the start. To avoid such issues, never add fields to DB entities that are not already defined on the model
itself.

# Local filesystem storage

Read [the storage layout](../../../docs/integrations/local-storage/README.md) and
the feature's filesystem specification before changing a storage path or lifecycle.
Implement filesystem operations in `integration-local-storage` behind the relevant
core repository port.

- Inject `StorageConfig` and resolve paths from its data, cache, or config root
  according to the storage layout. Honor overrides and keep computed paths within
  the intended root, including when a path crosses symbolic links.
- Use a stable application ID for paths that must survive a rename, where the
  feature defines an ID-based layout. Leave existing layouts compatible.
- Store file bytes in files and keep only model metadata in the database. Derive managed
  filenames from the stable item ID and the MIME-derived extension. Keep the same filename
  during staging and publication, and record an extension change as removal of the old path
  and addition of the new path in the same snapshot.
- For operations that also write to ArcadeDB, report success only after both
  stores agree. On failure, clean up only artifacts created by the failed
  operation and restore removed state where the feature contract requires it.
- Preserve component-owned content when a feature requires empty-directory
  deletion. Follow the feature's cleanup order and surface failures so the
  operation can be retried.
