package si.fri.ais.spec.core.models;

/** Change to a Spec reported by discovery or determined during reconciliation. */
public enum SpecProcessingEvent {
  NEW,
  UPDATED,
  MOVED,
  /** A previously retired item has returned. */
  REINTEGRATED,
  DELETED,
  /** Reconciliation found matching content and reused the existing publication. */
  NO_CHANGE
}
