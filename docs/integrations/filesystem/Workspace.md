# Workspace filesystem storage

On workspace creation, create `<data-root>/<workspace-uuid>/` using the data root from `StorageConfig`. User directories and workspace directories are separate. The workspace UUID keeps the directory stable when the code name changes. Components manage their own files inside the workspace directory.

Report creation as successful once both the directory and the [ArcadeDB record](../arcadedb/Workspace.md) exist. If creation fails, clean up any empty directory or record created by the failed attempt.

On workspace deletion, remove the directory once component cleanup is complete. Remove only the empty workspace directory. If files remain, report that deletion is blocked and preserve the workspace record and session references.

If the directory was removed and the ArcadeDB deletion transaction fails, restore the empty directory so the workspace can be used or deletion retried.

For existing installations, move each legacy `<data-root>/<user-uuid>/workspaces/<workspace-uuid>/` directory to `<data-root>/<workspace-uuid>/` before operating on that workspace. Preserve the original contents if the destination already exists.
