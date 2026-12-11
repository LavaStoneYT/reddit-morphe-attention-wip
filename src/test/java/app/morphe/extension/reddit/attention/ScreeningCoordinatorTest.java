package app.morphe.extension.reddit.attention;

import app.morphe.extension.reddit.trigger.TriggerScanner;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ScreeningCoordinatorTest {
    private static final LoadedRowFilter.Identity ID = new LoadedRowFilter.Identity("post","rev1");
    @Test public void pendingCoalescesAndWakesEverySurfaceThenThresholdUsesRawScore() throws Exception {
        var coordinator=new ScreeningCoordinator(()->0L);var started=new CountDownLatch(1);var release=new CountDownLatch(1);var wakes=new CountDownLatch(2);var calls=new AtomicInteger();
        Callable<TriggerScanner.Verdict> scan=()->{calls.incrementAndGet();started.countDown();release.await(3,TimeUnit.SECONDS);return new TriggerScanner.Verdict(false,.2);};
        try {
            assertEquals(ScreeningCoordinator.State.PENDING,coordinator.getOrSchedule(ID,false,null,scan,.1,wakes::countDown).state());
            assertTrue(started.await(2,TimeUnit.SECONDS));
            assertEquals(ScreeningCoordinator.State.PENDING,coordinator.getOrSchedule(ID,false,null,scan,.1,wakes::countDown).state());
            release.countDown();assertTrue(wakes.await(3,TimeUnit.SECONDS));
            assertEquals(ScreeningCoordinator.State.BLOCKED,coordinator.getOrSchedule(ID,false,null,scan,.1,()->{}).state());
            assertEquals(ScreeningCoordinator.State.CLEAR,coordinator.getOrSchedule(ID,false,null,scan,.3,()->{}).state());
            assertEquals(1,calls.get());
        } finally {release.countDown();coordinator.shutdownForTest();}
    }
    @Test public void failureBacksOffAndLaterRetriesWithoutClearing() throws Exception {
        var now=new AtomicLong(1000);var coordinator=new ScreeningCoordinator(now::get);var wake1=new CountDownLatch(1);var wake2=new CountDownLatch(1);var calls=new AtomicInteger();
        Callable<TriggerScanner.Verdict> scan=()->{if(calls.incrementAndGet()==1)throw new IOException("test");return new TriggerScanner.Verdict(false,.01);};
        try {
            coordinator.getOrSchedule(ID,false,null,scan,.1,wake1::countDown);assertTrue(wake1.await(2,TimeUnit.SECONDS));
            assertEquals(ScreeningCoordinator.State.FAILED,coordinator.getOrSchedule(ID,false,null,scan,.1,()->{}).state());assertEquals(1,calls.get());
            now.set(6000);coordinator.getOrSchedule(ID,false,null,scan,.1,wake2::countDown);assertTrue(wake2.await(2,TimeUnit.SECONDS));
            assertEquals(ScreeningCoordinator.State.CLEAR,coordinator.getOrSchedule(ID,false,null,scan,.1,()->{}).state());assertEquals(2,calls.get());
        } finally {coordinator.shutdownForTest();}
    }
    @Test public void oldRevisionCompletionCannotOverwriteNewRevision() throws Exception {
        var coordinator=new ScreeningCoordinator(()->0L);var started=new CountDownLatch(1);var release=new CountDownLatch(1);var newWake=new CountDownLatch(1);var oldWake=new CountDownLatch(1);
        var rev2=new LoadedRowFilter.Identity("post","rev2");
        try {
            coordinator.getOrSchedule(ID,false,null,()->{started.countDown();release.await(3,TimeUnit.SECONDS);return new TriggerScanner.Verdict(false,.01);},.1,oldWake::countDown);
            assertTrue(started.await(2,TimeUnit.SECONDS));
            coordinator.getOrSchedule(rev2,false,null,()->new TriggerScanner.Verdict(true,1),.1,newWake::countDown);
            assertTrue(oldWake.await(2,TimeUnit.SECONDS));assertTrue(newWake.await(2,TimeUnit.SECONDS));release.countDown();
            assertEquals(ScreeningCoordinator.State.BLOCKED,coordinator.getOrSchedule(rev2,false,null,()->{throw new AssertionError();},.1,()->{}).state());
        } finally {release.countDown();coordinator.shutdownForTest();}
    }
    @Test public void failedJobSchedulesWakeAtBackoffExpiry() throws Exception {
        var now=new AtomicLong(1000);var c=new ScreeningCoordinator(now::get);var first=new CountDownLatch(1);var retry=new CountDownLatch(1);
        try {
            c.getOrSchedule(ID,false,null,()->{throw new IOException("test");},.1,first::countDown);
            assertTrue(first.await(2,TimeUnit.SECONDS));
            now.set(5999); // one millisecond remains of the initial five-second backoff
            assertEquals(ScreeningCoordinator.State.FAILED,c.getOrSchedule(ID,false,null,()->null,.1,retry::countDown).state());
            assertTrue("no scheduled retry wake",retry.await(2,TimeUnit.SECONDS));
        } finally {c.shutdownForTest();}
    }
    @Test public void invalidScoreIsFailedNotClear() throws Exception {
        var c=new ScreeningCoordinator(()->0L);var wake=new CountDownLatch(1);
        try {
            c.getOrSchedule(ID,false,null,()->new TriggerScanner.Verdict(false,Double.NaN),.1,wake::countDown);assertTrue(wake.await(2,TimeUnit.SECONDS));
            assertEquals(ScreeningCoordinator.State.FAILED,c.getOrSchedule(ID,false,null,()->null,.1,()->{}).state());
        } finally {c.shutdownForTest();}
    }
}
