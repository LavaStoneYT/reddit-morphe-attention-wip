package app.morphe.extension.reddit.patches;

import app.morphe.extension.reddit.attention.LoadedRowFilter;
import app.morphe.extension.reddit.attention.ScreeningCoordinator;
import app.morphe.extension.reddit.trigger.TriggerScanner;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** TEST ONLY: asynchronous synthetic IDs, never actual Reddit content. */
public final class AttentionProbe {
    private static final String PREFIX = "t3_attention_synthetic_";
    private static final AtomicInteger pages = new AtomicInteger();
    private static final CountDownLatch release = new CountDownLatch(1), wake = new CountDownLatch(1);
    private static final ScreeningCoordinator coordinator = new ScreeningCoordinator(() -> System.nanoTime() / 1_000_000);
    private AttentionProbe() {}
    public static void releasePending() { release.countDown(); }
    public static boolean awaitWake() throws InterruptedException { return wake.await(3, TimeUnit.SECONDS); }
    public static List<?> filter(Object feed, List<?> items) {
        pages.incrementAndGet();
        if (items == null) return null;
        return LoadedRowFilter.filter(items, item -> {
            try {
                Method getId = item.getClass().getMethod("getLinkId"); getId.setAccessible(true);
                Object raw = getId.invoke(item);
                if (raw instanceof String id && id.startsWith(PREFIX))
                    return LoadedRowFilter.Classification.content(id, "synthetic-revision-1");
            } catch (ReflectiveOperationException | RuntimeException ignored) { }
            // This fallback is ONLY safe for a synthetic test: it is not a content classifier.
            return LoadedRowFilter.Classification.decoration();
        }, new LoadedRowFilter.Decisions() {
            public LoadedRowFilter.Verdict screening(LoadedRowFilter.Identity identity) {
                if (!identity.id().endsWith("pending")) return LoadedRowFilter.Verdict.CLEAR;
                var decision = coordinator.getOrSchedule(identity, false, null, () -> {
                    if (!release.await(3,TimeUnit.SECONDS)) throw new IllegalStateException("fixture timed out");
                    return new TriggerScanner.Verdict(false,.01);
                }, .1, wake::countDown);
                return switch (decision.state()) {
                    case CLEAR -> LoadedRowFilter.Verdict.CLEAR;
                    case PENDING -> LoadedRowFilter.Verdict.PENDING;
                    case BLOCKED -> LoadedRowFilter.Verdict.BLOCKED;
                    case FAILED -> LoadedRowFilter.Verdict.FAILED;
                };
            }
            public boolean withinQuota(LoadedRowFilter.Identity identity) { return true; }
        }, true, false);
    }
}
