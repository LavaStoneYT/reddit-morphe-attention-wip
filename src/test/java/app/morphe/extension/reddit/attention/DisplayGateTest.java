package app.morphe.extension.reddit.attention;

import static app.morphe.extension.reddit.attention.DisplayGate.Reason.*;
import static app.morphe.extension.reddit.attention.DisplayGate.Screening.*;
import static app.morphe.extension.reddit.limits.DailyPostQuota.Admission.*;
import static app.morphe.extension.reddit.limits.DailyPostQuota.Feed.*;
import static app.morphe.extension.reddit.limits.DailyPostQuota.Kind.*;
import static org.junit.Assert.*;
import app.morphe.extension.reddit.limits.DailyPostQuota;
import java.time.LocalDate;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;

public class DisplayGateTest {
    final AtomicLong clock = new AtomicLong(42_000);
    final DailyPostQuota.Store store = new DailyPostQuota.Store() {
        DailyPostQuota.State saved;
        public DailyPostQuota.State load() { return saved; }
        public void save(DailyPostQuota.State value) { saved = value; }
    };
    final DailyPostQuota quota = new DailyPostQuota(store, clock::get, () -> LocalDate.of(2026, 12, 3));
    final DisplayGate gate = new DisplayGate(quota);
    @Test public void pendingFailedAndBlockedNeverReserveOrSpend() {
        for (var v : new DisplayGate.Screening[]{PENDING, BLOCKED, FAILED})
            assertEquals(SCREENING, gate.request(HOME, 1, "one", TEXT, true, v).reason());
        assertTrue(quota.snapshot().home().isEmpty());
        var ticket = gate.request(HOME, 1, "one", TEXT, true, CLEAR).ticket();
        assertNotNull(ticket); assertTrue(quota.snapshot().home().isEmpty());
        assertEquals(LAST, gate.displayed(ticket, 1, true, CLEAR));
        assertEquals(Set.of("one"), quota.snapshot().home());
    }
    @Test public void concurrentReservationsDoNotSpendButPreventOverbooking() {
        var first = gate.request(HOME, 1, "a", TEXT, true, CLEAR);
        assertEquals(ALLOWED, first.reason());
        assertEquals(RESERVED, gate.request(HOME, 1, "a", TEXT, true, CLEAR).reason());
        assertEquals(FULL, gate.request(HOME, 1, "b", MEDIA, true, CLEAR).reason());
        assertTrue(quota.snapshot().home().isEmpty());
        gate.cancel(first.ticket()); gate.cancel(first.ticket());
        var second = gate.request(HOME, 1, "b", MEDIA, true, CLEAR);
        assertEquals(LAST, gate.displayed(second.ticket(), 1, true, CLEAR));
        assertEquals(Set.of("b"), quota.snapshot().homeMedia());
    }
    @Test public void countedRowsRemainAvailableAndHomeSearchAreSeparate() {
        var h = gate.request(HOME, 1, "a", TEXT, true, CLEAR);
        assertEquals(LAST, gate.displayed(h.ticket(), 1, true, CLEAR));
        var again = gate.request(HOME, 1, "a", TEXT, true, CLEAR);
        assertEquals(ALREADY_SEEN, gate.displayed(again.ticket(), 1, true, CLEAR));
        assertEquals(FULL, gate.request(HOME, 1, "b", TEXT, true, CLEAR).reason());
        var s = gate.request(SEARCH, 1, "a", TEXT, true, CLEAR);
        assertEquals(LAST, gate.displayed(s.ticket(), 1, true, CLEAR));
    }
    @Test public void disabledQuotaAndFilterOperateIndependently() {
        assertEquals(SCREENING, gate.request(HOME, 0, "x", TEXT, true, PENDING).reason());
        var a = gate.request(HOME, 0, "x", TEXT, false, PENDING);
        assertEquals(OFF, gate.displayed(a.ticket(), 0, false, PENDING));
        assertTrue(quota.snapshot().home().isEmpty());
        var b = gate.request(HOME, 1, "y", TEXT, false, FAILED);
        assertEquals(LAST, gate.displayed(b.ticket(), 1, false, FAILED));
    }
    @Test public void changedVerdictAndStaleWindowDoNotSpend() {
        var a = gate.request(HOME, 1, "a", TEXT, true, CLEAR);
        assertEquals(EXCLUDED, gate.displayed(a.ticket(), 1, true, BLOCKED));
        assertTrue(quota.snapshot().home().isEmpty());
        var b = gate.request(HOME, 1, "b", TEXT, true, CLEAR);
        clock.addAndGet(DailyPostQuota.WINDOW_MILLIS);
        var c = gate.request(HOME, 1, "c", TEXT, true, CLEAR);
        assertEquals(EXCLUDED, gate.displayed(b.ticket(), 1, true, CLEAR));
        assertEquals(LAST, gate.displayed(c.ticket(), 1, true, CLEAR));
        assertEquals(Set.of("c"), quota.snapshot().home());
    }
    @Test public void ticketCannotBeReusedAndInvalidInputsAreRejected() {
        var t = gate.request(HOME, 1, "a", TEXT, true, CLEAR).ticket();
        gate.cancel(t);
        assertThrows(IllegalStateException.class, () -> gate.displayed(t, 1, true, CLEAR));
        assertThrows(IllegalArgumentException.class, () -> gate.request(HOME, -1, "a", TEXT, true, CLEAR));
        assertThrows(IllegalArgumentException.class, () -> gate.request(HOME, 1, "", TEXT, true, CLEAR));
    }
}
