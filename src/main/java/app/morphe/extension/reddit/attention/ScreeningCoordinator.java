package app.morphe.extension.reddit.attention;

import app.morphe.extension.reddit.trigger.TriggerScanner;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Bounded asynchronous screening state for immutable content revisions. It has no
 * Reddit hooks, persistence, media adapter or UI: callers must retain loaded rows,
 * re-run selection on wake, and screen EVERY required surface before rendering.
 */
public final class ScreeningCoordinator {
    public enum State { PENDING, CLEAR, BLOCKED, FAILED }
    public record Result(State state, TriggerScanner.Verdict raw) {}
    private enum Phase { PENDING, COMPLETE, FAILED }
    private static final int CAPACITY = 256;
    private static final long INITIAL_BACKOFF_MS = 5_000, MAX_BACKOFF_MS = 5 * 60_000;
    private static final class Entry {
        final LoadedRowFilter.Identity identity;
        Phase phase = Phase.PENDING;
        TriggerScanner.Verdict raw;
        int failures;
        long retryAt;
        final LinkedHashSet<Runnable> wakes = new LinkedHashSet<>();
        ScheduledFuture<?> retryWake;
        Entry(LoadedRowFilter.Identity identity, int failures) { this.identity=identity; this.failures=failures; }
    }
    private final ScanScheduler scheduler;
    private final LongSupplier monotonicMillis;
    private final ScheduledThreadPoolExecutor retryTimer = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "Reddit-screen-retry"); thread.setDaemon(true); return thread;
    });
    // Canonical ID -> latest revision. Bounded independently of content text and payloads.
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>(16, .75f, true);
    public ScreeningCoordinator(LongSupplier monotonicMillis) { this(new ScanScheduler(), monotonicMillis); }
    ScreeningCoordinator(ScanScheduler scheduler, LongSupplier monotonicMillis) {
        this.scheduler=Objects.requireNonNull(scheduler); this.monotonicMillis=Objects.requireNonNull(monotonicMillis);
        retryTimer.setRemoveOnCancelPolicy(true);
    }

    /**
     * Returns immediately. threshold is evaluated against raw probability each call,
     * so changing it does not require another provider request. Queue rejection and
     * exceptions never clear content; a later call may retry after bounded backoff.
     */
    public Result getOrSchedule(LoadedRowFilter.Identity identity, boolean hasMedia, Object scope,
                                Callable<TriggerScanner.Verdict> scan, double threshold, Runnable wake) {
        Objects.requireNonNull(identity); Objects.requireNonNull(scan); Objects.requireNonNull(wake);
        if (!Double.isFinite(threshold) || threshold < 0 || threshold > 1) throw new IllegalArgumentException("threshold");
        Entry next;
        List<Runnable> staleWakes=List.of();
        synchronized (this) {
            Entry old=entries.get(identity.id());
            if (old!=null && old.identity.equals(identity)) {
                if (old.phase==Phase.COMPLETE) return result(old.raw,threshold);
                if (old.phase==Phase.PENDING) {
                    if (old.wakes.size()>=32 && !old.wakes.contains(wake)) return new Result(State.FAILED,null);
                    old.wakes.add(wake);
                    return new Result(State.PENDING,null);
                }
                long now=monotonicMillis.getAsLong();
                if (now<old.retryAt) {
                    if (old.wakes.size()>=32 && !old.wakes.contains(wake)) return new Result(State.FAILED,null);
                    old.wakes.add(wake);
                    if (old.retryWake==null)
                        old.retryWake=retryTimer.schedule(()->retryWake(old),old.retryAt-now,TimeUnit.MILLISECONDS);
                    return new Result(State.FAILED,null);
                }
            }
            if (old==null && entries.size()>=CAPACITY && !evictFinished()) return new Result(State.FAILED,null);
            int failures=old!=null && old.identity.equals(identity) ? old.failures : 0;
            if (old!=null) {
                if (old.retryWake!=null) old.retryWake.cancel(false);
                staleWakes=List.copyOf(old.wakes);old.wakes.clear();
            }
            next=new Entry(identity,failures); next.wakes.add(wake); entries.put(identity.id(),next);
        }
        staleWakes.forEach(ScreeningCoordinator::wake);
        Object ticket=scheduler.submit(hasMedia,scope,()->{
            try {
                TriggerScanner.Verdict verdict=scan.call();
                if (verdict==null || !Double.isFinite(verdict.maximum()) || verdict.maximum() < -1 || verdict.maximum()>1)
                    throw new IllegalStateException("invalid screening verdict");
                complete(next,verdict);
            } catch (Throwable failure) {
                fail(next);
                if (failure instanceof Error error) throw error;
            }
        },()->fail(next));
        if (ticket==null) fail(next);
        return new Result(State.PENDING,null);
    }
    private synchronized boolean evictFinished() {
        for (var iterator=entries.entrySet().iterator();iterator.hasNext();) {
            Map.Entry<String,Entry> item=iterator.next();
            if (item.getValue().phase!=Phase.PENDING && item.getValue().wakes.isEmpty()) {
                if (item.getValue().retryWake!=null) item.getValue().retryWake.cancel(false);
                iterator.remove();return true;
            }
        }
        return false;
    }
    private static Result result(TriggerScanner.Verdict verdict,double threshold) {
        return new Result(verdict.hides(threshold)?State.BLOCKED:State.CLEAR,verdict);
    }
    private void complete(Entry entry,TriggerScanner.Verdict verdict) {
        List<Runnable> notifications=List.of();
        synchronized (this) {
            if (entries.get(entry.identity.id())==entry && entry.phase==Phase.PENDING) {
                entry.raw=verdict;entry.phase=Phase.COMPLETE;
                notifications=List.copyOf(entry.wakes);entry.wakes.clear();
            }
        }
        notifications.forEach(ScreeningCoordinator::wake);
    }
    private void fail(Entry entry) {
        List<Runnable> notifications=List.of();
        synchronized (this) {
            if (entries.get(entry.identity.id())==entry && entry.phase==Phase.PENDING) {
                entry.phase=Phase.FAILED;entry.failures=Math.min(entry.failures+1,16);
                long delay=Math.min(MAX_BACKOFF_MS,INITIAL_BACKOFF_MS << Math.min(entry.failures-1,10));
                long now=monotonicMillis.getAsLong(); entry.retryAt=now>Long.MAX_VALUE-delay?Long.MAX_VALUE:now+delay;
                notifications=List.copyOf(entry.wakes);entry.wakes.clear();
            }
        }
        notifications.forEach(ScreeningCoordinator::wake);
    }
    private void retryWake(Entry entry) {
        List<Runnable> notifications=List.of();
        synchronized (this) {
            if (entries.get(entry.identity.id())==entry && entry.phase==Phase.FAILED) {
                entry.retryWake=null; notifications=List.copyOf(entry.wakes);entry.wakes.clear();
            }
        }
        notifications.forEach(ScreeningCoordinator::wake);
    }
    private static void wake(Runnable wake) {try {wake.run();} catch (RuntimeException ignored) {}}
    void shutdownForTest() { retryTimer.shutdownNow(); scheduler.shutdownForTest(); }
}
