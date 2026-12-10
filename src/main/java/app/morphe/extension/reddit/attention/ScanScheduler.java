package app.morphe.extension.reddit.attention;

import java.lang.ref.WeakReference;
import java.util.AbstractQueue;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** One media graph at a time; text-only graphs use their own independent pool. */
final class ScanScheduler {
    private static final class Work implements Runnable {
        final Runnable task, evicted;
        WeakReference<Object> scope;
        Work(Runnable task, Runnable evicted, Object scope) {
            this.task = task; this.evicted = evicted; this.scope = new WeakReference<>(scope);
        }
        @Override public void run() { task.run(); }
        // Notification is best-effort; a faulty callback must not make an accepted
        // task appear rejected or prevent other pending tasks from being notified.
        void notifyEvicted() { try { evicted.run(); } catch (RuntimeException ignored) {} }
    }
    /** Bounded FIFO within each priority. Selection and context changes share one lock. */
    private static final class Queue extends AbstractQueue<Runnable> implements BlockingQueue<Runnable> {
        private final int capacity;
        private final List<Work> items = new ArrayList<>();
        private WeakReference<Object> active = new WeakReference<>(null);
        Queue(int capacity) { this.capacity = capacity; }
        synchronized void activate(Object scope) { active = new WeakReference<>(scope); notifyAll(); }
        synchronized void promote(Work work, Object scope) { if (items.contains(work)) work.scope = new WeakReference<>(scope); }
        private boolean priority(Work work) { Object a = active.get(); return a != null && a == work.scope.get(); }
        private int next() {
            for (int i = 0; i < items.size(); i++) if (priority(items.get(i))) return i;
            return items.isEmpty() ? -1 : 0;
        }
        @Override public boolean offer(Runnable value) {
            Work work = (Work) value, victim = null;
            synchronized (this) {
                if (items.size() >= capacity) {
                    if (!priority(work)) return false;
                    for (int i = items.size() - 1; i >= 0; i--) if (!priority(items.get(i))) { victim = items.remove(i); break; }
                    if (victim == null) return false;
                }
                items.add(work); notifyAll();
            }
            if (victim != null) victim.notifyEvicted();
            return true;
        }
        @Override public synchronized Runnable poll() { int i = next(); if (i < 0) return null; Work w = items.remove(i); notifyAll(); return w; }
        @Override public synchronized Runnable peek() { int i = next(); return i < 0 ? null : items.get(i); }
        @Override public synchronized Runnable take() throws InterruptedException {
            while (items.isEmpty()) wait(); return poll();
        }
        @Override public synchronized Runnable poll(long timeout, TimeUnit unit) throws InterruptedException {
            long nanos = unit.toNanos(timeout), end = System.nanoTime() + nanos;
            while (items.isEmpty()) {
                if (nanos <= 0) return null;
                TimeUnit.NANOSECONDS.timedWait(this, nanos); nanos = end - System.nanoTime();
            }
            return poll();
        }
        @Override public void put(Runnable r) throws InterruptedException {
            synchronized (this) { while (items.size() >= capacity) wait(); }
            // ThreadPoolExecutor uses offer, not put; tolerate races with another producer.
            while (!offer(r)) synchronized (this) { while (items.size() >= capacity) wait(); }
        }
        @Override public boolean offer(Runnable r, long timeout, TimeUnit unit) throws InterruptedException {
            long nanos = unit.toNanos(timeout), end = System.nanoTime() + nanos;
            do {
                if (offer(r)) return true;
                synchronized (this) {
                    if (items.size() < capacity) continue;
                    if (nanos <= 0) return false;
                    TimeUnit.NANOSECONDS.timedWait(this, nanos);
                }
                nanos = end - System.nanoTime();
            } while (nanos > 0);
            return false;
        }
        @Override public synchronized int size() { return items.size(); }
        @Override public synchronized int remainingCapacity() { return capacity - items.size(); }
        @Override public synchronized Iterator<Runnable> iterator() { return new ArrayList<Runnable>(items).iterator(); }
        @Override public synchronized boolean remove(Object item) { boolean removed = items.remove(item); if (removed) notifyAll(); return removed; }
        @Override public synchronized void clear() { items.clear(); notifyAll(); }
        @Override public int drainTo(Collection<? super Runnable> out) { return drainTo(out, Integer.MAX_VALUE); }
        @Override public synchronized int drainTo(Collection<? super Runnable> out, int max) {
            if (out == this) throw new IllegalArgumentException();
            int count = 0; while (count < max && !items.isEmpty()) { out.add(items.remove(next())); count++; }
            notifyAll(); return count;
        }
    }
    private final Queue mediaQueue = new Queue(2), textQueue = new Queue(24);
    private final ThreadPoolExecutor media = pool(1, mediaQueue, "Reddit-media-scan");
    private final ThreadPoolExecutor text = pool(6, textQueue, "Reddit-text-scan");
    private WeakReference<Object> active = new WeakReference<>(null);

    private static ThreadPoolExecutor pool(int size, Queue queue, String name) {
        var result = new ThreadPoolExecutor(size, size, 20, TimeUnit.SECONDS, queue, task -> {
            Thread thread = new Thread(task, name); thread.setDaemon(true); return thread;
        });
        result.allowCoreThreadTimeOut(true); return result;
    }
    /** Called as the current surface renders, not when its background timeline loads. */
    synchronized void activate(Object scope, boolean conversation) {
        Object desired = conversation ? scope : null;
        if (active.get() == desired) return;
        active = new WeakReference<>(desired); mediaQueue.activate(desired); textQueue.activate(desired);
    }
    synchronized Object submit(boolean hasMedia, Object scope, Runnable task, Runnable evicted) {
        Work work = new Work(task, evicted, scope);
        try { (hasMedia ? media : text).execute(work); return work; }
        catch (RejectedExecutionException rejected) { return null; }
    }
    /** A post already queued in another surface becomes priority when opened in this one. */
    synchronized void promote(Object ticket, Object scope) {
        if (!(ticket instanceof Work w) || scope == null || scope != active.get()) return;
        mediaQueue.promote(w, scope); textQueue.promote(w, scope);
    }
    boolean submit(boolean hasMedia, Runnable task) { return submit(hasMedia, null, task, () -> {}) != null; }
    /** Notify each discarded queued job so its owner can leave the pending state.
     * Running work is not cancelled. Callbacks run outside the scheduler lock. */
    void clearPending() {
        List<Runnable> discarded = new ArrayList<>();
        synchronized (this) {
            mediaQueue.drainTo(discarded);
            textQueue.drainTo(discarded);
        }
        for (Runnable item : discarded) ((Work) item).notifyEvicted();
    }
    void shutdownForTest() { media.shutdownNow(); text.shutdownNow(); }
}
