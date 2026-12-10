package app.morphe.extension.reddit.attention;

import static org.junit.Assert.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class ScanSchedulerTest {
    @Test public void mediaJobsSerializeWhileTextOnlyJobsProceed() throws Exception {
        var scheduler = new ScanScheduler();
        var firstStarted = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var secondStarted = new CountDownLatch(1);
        var textStarted = new CountDownLatch(1);
        var running = new AtomicInteger();
        var peak = new AtomicInteger();
        try {
            assertTrue(scheduler.submit(true, () -> {
                peak.accumulateAndGet(running.incrementAndGet(), Math::max);
                firstStarted.countDown();
                try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                running.decrementAndGet();
            }));
            assertTrue(firstStarted.await(2, TimeUnit.SECONDS));
            assertTrue(scheduler.submit(true, () -> {
                peak.accumulateAndGet(running.incrementAndGet(), Math::max);
                secondStarted.countDown(); running.decrementAndGet();
            }));
            assertTrue(scheduler.submit(false, textStarted::countDown));
            assertTrue("text-only job blocked by media", textStarted.await(2, TimeUnit.SECONDS));
            assertFalse("two media jobs ran together", secondStarted.await(200, TimeUnit.MILLISECONDS));
            release.countDown();
            assertTrue(secondStarted.await(2, TimeUnit.SECONDS));
            assertEquals(1, peak.get());
        } finally { release.countDown(); scheduler.shutdownForTest(); }
    }
    @Test public void textJobsRunInParallelAndPendingMediaCanBeCleared() throws Exception {
        var scheduler = new ScanScheduler();
        var mediaStarted = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var staleStarted = new CountDownLatch(1);
        var textsStarted = new CountDownLatch(2);
        try {
            assertTrue(scheduler.submit(true, () -> {
                mediaStarted.countDown();
                try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }));
            assertTrue(mediaStarted.await(2, TimeUnit.SECONDS));
            assertTrue(scheduler.submit(true, staleStarted::countDown));
            scheduler.clearPending();
            Runnable text = () -> {
                textsStarted.countDown();
                try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            };
            assertTrue(scheduler.submit(false, text));
            assertTrue(scheduler.submit(false, text));
            assertTrue("text jobs did not overlap", textsStarted.await(2, TimeUnit.SECONDS));
            release.countDown();
            assertFalse("cleared media job ran", staleStarted.await(300, TimeUnit.MILLISECONDS));
        } finally { release.countDown(); scheduler.shutdownForTest(); }
    }
    @Test public void mediaBacklogIsBoundedAndTextDoesNotWaitForIt() throws Exception {
        var scheduler = new ScanScheduler();
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var text = new CountDownLatch(1);
        try {
            assertTrue(scheduler.submit(true, () -> {
                started.countDown();
                try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }));
            assertTrue(started.await(2, TimeUnit.SECONDS));
            assertTrue(scheduler.submit(true, () -> {}));
            assertTrue(scheduler.submit(true, () -> {}));
            assertFalse("media backlog should be bounded", scheduler.submit(true, () -> {}));
            assertTrue(scheduler.submit(false, text::countDown));
            assertTrue("media backlog blocked text", text.await(2, TimeUnit.SECONDS));
        } finally { release.countDown(); scheduler.shutdownForTest(); }
    }
    @Test public void conversationMediaDisplacesPendingTimelineWithoutInterruptingRunning() throws Exception {
        var scheduler = new ScanScheduler(); var scope = new Object();
        var start = new CountDownLatch(1); var release = new CountDownLatch(1); var done = new CountDownLatch(2);
        var events = new java.util.concurrent.CopyOnWriteArrayList<String>(); var evicted = new AtomicInteger();
        try {
            assertNotNull(scheduler.submit(true, null, () -> { start.countDown(); try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { events.add("interrupted"); } }, () -> {}));
            assertTrue(start.await(2, TimeUnit.SECONDS));
            assertNotNull(scheduler.submit(true, null, () -> { events.add("home1"); done.countDown(); }, () -> evicted.incrementAndGet()));
            assertNotNull(scheduler.submit(true, null, () -> events.add("home2"), () -> evicted.incrementAndGet()));
            scheduler.activate(scope, true);
            assertNotNull(scheduler.submit(true, scope, () -> { events.add("reply"); done.countDown(); }, () -> {}));
            assertEquals(1, evicted.get()); assertTrue(events.isEmpty());
            release.countDown(); assertTrue(done.await(2, TimeUnit.SECONDS));
            assertEquals(java.util.List.of("reply", "home1"), events);
        } finally { release.countDown(); scheduler.shutdownForTest(); }
    }
    @Test public void alreadyQueuedPostIsPromotedAndOldConversationDemoted() throws Exception {
        var scheduler = new ScanScheduler(); var first = new Object(); var second = new Object();
        var start = new CountDownLatch(1); var release = new CountDownLatch(1); var done = new CountDownLatch(2);
        var events = new java.util.concurrent.CopyOnWriteArrayList<String>();
        try {
            assertTrue(scheduler.submit(true, () -> { start.countDown(); try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {} }));
            assertTrue(start.await(2, TimeUnit.SECONDS));
            scheduler.activate(first, true);
            assertNotNull(scheduler.submit(true, first, () -> { events.add("old"); done.countDown(); }, () -> {}));
            Object ticket = scheduler.submit(true, null, () -> { events.add("new"); done.countDown(); }, () -> {});
            assertNotNull(ticket);
            scheduler.activate(second, true); scheduler.promote(ticket, second);
            release.countDown(); assertTrue(done.await(2, TimeUnit.SECONDS));
            assertEquals(java.util.List.of("new", "old"), events);
        } finally { release.countDown(); scheduler.shutdownForTest(); }
    }
    @Test public void conversationTextDisplacesTimelineTextAtCapacity() throws Exception {
        var scheduler = new ScanScheduler(); var scope = new Object(); var running = new CountDownLatch(6);
        var release = new CountDownLatch(1); var reply = new CountDownLatch(1); var evicted = new AtomicInteger();
        try {
            for (int i = 0; i < 6; i++) assertNotNull(scheduler.submit(false, null, () -> { running.countDown(); try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {} }, () -> {}));
            assertTrue(running.await(2, TimeUnit.SECONDS));
            for (int i = 0; i < 24; i++) assertNotNull(scheduler.submit(false, null, () -> {}, evicted::incrementAndGet));
            scheduler.activate(scope, true);
            assertNotNull(scheduler.submit(false, scope, reply::countDown, () -> {}));
            assertEquals(1, evicted.get()); release.countDown(); assertTrue(reply.await(2, TimeUnit.SECONDS));
        } finally { release.countDown(); scheduler.shutdownForTest(); }
    }
    @Test public void clearingPendingNotifiesEveryDiscardedJobEvenIfCallbackThrows() throws Exception {
        var scheduler = new ScanScheduler();
        var started = new CountDownLatch(1); var release = new CountDownLatch(1);
        var callbacks = new AtomicInteger(); var ran = new AtomicInteger();
        try {
            assertNotNull(scheduler.submit(true, null, () -> {
                started.countDown();
                try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }, () -> fail("running job must not be evicted")));
            assertTrue(started.await(2, TimeUnit.SECONDS));
            assertNotNull(scheduler.submit(true, null, ran::incrementAndGet, () -> { callbacks.incrementAndGet(); throw new IllegalStateException("fixture"); }));
            assertNotNull(scheduler.submit(true, null, ran::incrementAndGet, callbacks::incrementAndGet));
            scheduler.clearPending(); scheduler.clearPending();
            assertEquals(2, callbacks.get()); assertEquals(0, ran.get());
        } finally { release.countDown(); scheduler.shutdownForTest(); }
    }
    @Test public void throwingEvictionCallbackDoesNotRejectAcceptedPriorityTask() throws Exception {
        var scheduler = new ScanScheduler(); var active = new Object();
        var started = new CountDownLatch(1); var release = new CountDownLatch(1); var acceptedRan = new CountDownLatch(1);
        try {
            assertTrue(scheduler.submit(true, () -> {
                started.countDown();
                try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }));
            assertTrue(started.await(2, TimeUnit.SECONDS));
            assertNotNull(scheduler.submit(true, null, () -> {}, () -> {}));
            assertNotNull(scheduler.submit(true, null, () -> {}, () -> { throw new IllegalStateException("fixture"); }));
            scheduler.activate(active, true);
            assertNotNull(scheduler.submit(true, active, acceptedRan::countDown, () -> {}));
            release.countDown(); assertTrue(acceptedRan.await(2, TimeUnit.SECONDS));
        } finally { release.countDown(); scheduler.shutdownForTest(); }
    }
    @Test public void leavingThreadRemovesItsPriorityAndRestoresFifo() throws Exception {
        var scheduler = new ScanScheduler(); var thread = new Object(); var started = new CountDownLatch(1);
        var release = new CountDownLatch(1); var done = new CountDownLatch(2);
        var order = new java.util.concurrent.CopyOnWriteArrayList<String>();
        try {
            assertTrue(scheduler.submit(true, () -> { started.countDown(); try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {} }));
            assertTrue(started.await(2, TimeUnit.SECONDS));
            assertNotNull(scheduler.submit(true, null, () -> { order.add("home"); done.countDown(); }, () -> {}));
            scheduler.activate(thread, true);
            assertNotNull(scheduler.submit(true, thread, () -> { order.add("reply"); done.countDown(); }, () -> {}));
            scheduler.activate(new Object(), false);
            release.countDown(); assertTrue(done.await(2, TimeUnit.SECONDS));
            assertEquals(java.util.List.of("home", "reply"), order);
        } finally { release.countDown(); scheduler.shutdownForTest(); }
    }
}
