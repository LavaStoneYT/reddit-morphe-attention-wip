package app.morphe.extension.reddit.limits;
import static app.morphe.extension.reddit.limits.DailyPostQuota.Admission.*;
import static app.morphe.extension.reddit.limits.DailyPostQuota.Feed.*;
import static org.junit.Assert.*;
import java.time.LocalDate;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

public class DailyPostQuotaTest {
    private final AtomicLong now = new AtomicLong(1_000_000_000L);
    private final AtomicReference<LocalDate> day = new AtomicReference<>(LocalDate.of(2026,12,3));
    private final DailyPostQuota.Store store = new DailyPostQuota.Store() {
        DailyPostQuota.State state;
        @Override public DailyPostQuota.State load() { return state; }
        @Override public void save(DailyPostQuota.State value) { state=value; }
    };
    private DailyPostQuota engine() { return new DailyPostQuota(store, now::get, day::get); }
    @Test public void onlyUniqueVisibleEligiblePostsSpendSeparateBudgets() {
        var q=engine(); assertEquals(OFF,q.displayed(HOME,0,"off",false));
        assertEquals(EXCLUDED,q.displayed(HOME,2,"hidden",true)); assertEquals(EXCLUDED,q.displayed(HOME,2,null,false));
        assertEquals(DISPLAY,q.displayed(HOME,2,"first",false)); assertEquals(ALREADY_SEEN,q.displayed(HOME,2,"first",false));
        assertEquals(LAST,q.displayed(HOME,2,"last",false)); assertEquals(CLOSED,q.displayed(HOME,2,"unseen",false));
        assertEquals(LAST,q.displayed(SEARCH,1,"first",false)); assertEquals(Set.of("first","last"),engine().snapshot().home());
        assertEquals(Set.of("first"),engine().snapshot().search());
    }
    @Test public void preloadedButUnseenRowsCannotSpendOrDisplayAfterLimit() {
        var q=engine(); assertEquals(LAST,q.displayed(HOME,1,"first",false));
        assertEquals(CLOSED,q.displayed(HOME,1,"already-loaded-but-unseen",false));
        assertEquals(ALREADY_SEEN,q.displayed(HOME,1,"first",false));
    }
    @Test public void categoryPersistenceAndUntypedMigrationNeverSpendAgain() {
        store.save(new DailyPostQuota.State(now.get(),Set.of("old"),Set.of(),null));
        var q=engine(); assertEquals(ALREADY_SEEN,q.displayed(HOME,3,"old",false,DailyPostQuota.Kind.MEDIA));
        assertEquals(Set.of("old"),q.snapshot().homeMedia()); assertEquals(DISPLAY,q.displayed(HOME,3,"text",false,DailyPostQuota.Kind.TEXT));
        assertEquals(ALREADY_SEEN,q.displayed(HOME,3,"text",false,DailyPostQuota.Kind.MEDIA));
        assertEquals(Set.of("text"),engine().snapshot().homeText()); assertEquals(Set.of("old"),engine().snapshot().homeMedia());
        assertEquals(LAST,q.displayed(SEARCH,1,"old",false,DailyPostQuota.Kind.TEXT));
        now.addAndGet(DailyPostQuota.WINDOW_MILLIS); assertTrue(q.snapshot().homeMedia().isEmpty()); assertTrue(q.snapshot().searchText().isEmpty());
    }
    @Test public void bothBudgetsResetTogetherAtExactlySixteenHoursAndSurviveRestart() {
        long start=now.get(); var q=engine(); assertEquals(LAST,q.displayed(HOME,1,"home",false));
        now.addAndGet(7*60*60*1000L); assertEquals(LAST,q.displayed(SEARCH,1,"search",false));
        now.set(start+DailyPostQuota.WINDOW_MILLIS-1); var restarted=engine();
        assertTrue(restarted.exhausted(HOME,1)); assertTrue(restarted.exhausted(SEARCH,1));
        now.incrementAndGet(); assertFalse(restarted.exhausted(HOME,1)); assertFalse(restarted.exhausted(SEARCH,1));
        assertEquals(start+DailyPostQuota.WINDOW_MILLIS,restarted.snapshot().windowStartMillis());
        assertTrue(restarted.snapshot().home().isEmpty()); assertTrue(restarted.snapshot().search().isEmpty());
        assertEquals(LAST,restarted.displayed(HOME,1,"home",false));
    }
    @Test public void calendarMidnightDoesNotResetButAnimationStaysOncePerLocalDay() {
        var q=engine(); assertEquals(LAST,q.displayed(HOME,1,"one",false)); assertTrue(q.claimHomeAnimation(1));
        day.set(day.get().plusDays(1)); assertTrue(q.exhausted(HOME,1)); assertTrue(q.claimHomeAnimation(1));
        now.addAndGet(DailyPostQuota.WINDOW_MILLIS); assertFalse(q.exhausted(HOME,1));
        assertEquals(LAST,q.displayed(HOME,1,"two",false)); assertFalse(q.claimHomeAnimation(1));
    }
    @Test public void missedWindowsMaintainCadenceAndBackwardClockDoesNotForgiveCounts() {
        long start=now.get(); var q=engine(); q.displayed(HOME,1,"one",false);
        now.set(start-1000); assertTrue(q.exhausted(HOME,1));
        now.set(start+3*DailyPostQuota.WINDOW_MILLIS+1234); assertFalse(q.exhausted(HOME,1));
        assertEquals(start+3*DailyPostQuota.WINDOW_MILLIS,q.snapshot().windowStartMillis());
    }
}
