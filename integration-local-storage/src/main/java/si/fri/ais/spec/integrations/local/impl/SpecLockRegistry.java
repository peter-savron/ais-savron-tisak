package si.fri.ais.spec.integrations.local.impl;

import java.util.UUID;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.function.Function;
import java.util.function.Supplier;

/** Keeps a keyed lock alive while callers hold it or wait for it. */
final class SpecLockRegistry<L> {
  private final ConcurrentHashMap<UUID, Entry<L>> entries = new ConcurrentHashMap<>();
  private final Supplier<L> factory;

  SpecLockRegistry(Supplier<L> factory) {
    this.factory = factory;
  }

  Scope acquire(UUID id, Function<L, Lock> selectLock) {
    return acquire(id, selectLock, false).orElseThrow();
  }

  Optional<Scope> tryAcquire(UUID id, Function<L, Lock> selectLock) {
    return acquire(id, selectLock, true);
  }

  private Optional<Scope> acquire(UUID id, Function<L, Lock> selectLock, boolean nonBlocking) {
    Entry<L> entry = entries.compute(id, (key, existing) -> {
      Entry<L> selected = existing == null ? new Entry<>(factory.get()) : existing;
      selected.users++;
      return selected;
    });
    Lock lock = selectLock.apply(entry.lock);
    if (nonBlocking) {
      if (!lock.tryLock()) {
        release(id);
        return Optional.empty();
      }
    } else {
      lock.lock();
    }
    return Optional.of(() -> {
      lock.unlock();
      release(id);
    });
  }

  private void release(UUID id) {
    entries.compute(id, (key, current) -> --current.users == 0 ? null : current);
  }

  @FunctionalInterface
  interface Scope extends AutoCloseable {
    @Override
    void close();
  }

  private static final class Entry<L> {
    private final L lock;
    private int users;

    private Entry(L lock) {
      this.lock = lock;
    }
  }
}
