package app.morphe.extension.reddit.attention;

import app.morphe.extension.reddit.limits.DailyPostQuota;
import app.morphe.extension.reddit.limits.DailyPostQuota.Feed;
import app.morphe.extension.reddit.limits.DailyPostQuota.Kind;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Standalone admission primitive, NOT a Reddit rendering hook.
 *
 * One shared instance must serve all surfaces in the process. A reservation only
 * coordinates concurrent viewport admissions; it is not a displayed post or a quota
 * charge. The caller must release cancelled/off-screen tickets and must call displayed
 * only after a verified visible draw. A real UI integration must prevent frames while a
 * decision is pending, synchronize limit/filter changes, and schedule recomposition.
 */
public final class DisplayGate {
    public enum Screening { CLEAR, PENDING, BLOCKED, FAILED }
    public enum Reason { ALLOWED, SCREENING, FULL, RESERVED }
    public record Decision(Reason reason, Ticket ticket) {
        public boolean allowed() { return reason == Reason.ALLOWED; }
    }
    public static final class Ticket {
        private final Feed feed; private final String id; private final Kind kind;
        private final long window; private final boolean reserved;
        private boolean finished;
        private Ticket(Feed feed, String id, Kind kind, long window, boolean reserved) {
            this.feed = feed; this.id = id; this.kind = kind; this.window = window; this.reserved = reserved;
        }
    }
    private final DailyPostQuota quota;
    private final Map<Feed, Map<String, Ticket>> reservations = new EnumMap<>(Feed.class);
    private long window = Long.MIN_VALUE;

    public DisplayGate(DailyPostQuota quota) {
        this.quota = Objects.requireNonNull(quota);
        for (Feed feed : Feed.values()) reservations.put(feed, new HashMap<>());
    }
    private DailyPostQuota.State state() {
        var state = quota.snapshot();
        if (state.windowStartMillis() != window) {
            for (var tickets : reservations.values()) tickets.clear();
            window = state.windowStartMillis();
        }
        return state;
    }
    public synchronized Decision request(Feed feed, int limit, String id, Kind kind,
                                         boolean filterEnabled, Screening screening) {
        Objects.requireNonNull(feed); Objects.requireNonNull(screening);
        if (id == null || id.isEmpty()) throw new IllegalArgumentException("post id required");
        if (limit < 0) throw new IllegalArgumentException("negative limit");
        if (filterEnabled && screening != Screening.CLEAR) return new Decision(Reason.SCREENING, null);
        var state = state(); var ids = state.ids(feed);
        boolean reserve = limit > 0 && !ids.contains(id);
        if (reserve) {
            var pending = reservations.get(feed);
            if (pending.containsKey(id)) return new Decision(Reason.RESERVED, null);
            if ((long) ids.size() + pending.size() >= limit) return new Decision(Reason.FULL, null);
        }
        Ticket ticket = new Ticket(feed, id, kind == null ? Kind.UNKNOWN : kind, window, reserve);
        if (reserve) reservations.get(feed).put(id, ticket);
        return new Decision(Reason.ALLOWED, ticket);
    }
    /** Call only from a verified draw signal, not precomposition, prefetch or screening. */
    public synchronized DailyPostQuota.Admission displayed(Ticket ticket, int limit,
                                                            boolean filterEnabled, Screening screening) {
        Objects.requireNonNull(ticket); Objects.requireNonNull(screening);
        if (limit < 0) throw new IllegalArgumentException("negative limit");
        if (ticket.finished) throw new IllegalStateException("ticket already finished");
        var current = state();
        if (ticket.window != current.windowStartMillis()) {
            ticket.finished = true;
            return DailyPostQuota.Admission.EXCLUDED;
        }
        // A verdict might change between request and draw; the renderer must recheck
        // before drawing. Never count an unverified or blocked result here.
        if (filterEnabled && screening != Screening.CLEAR) {
            releaseInternal(ticket); return DailyPostQuota.Admission.EXCLUDED;
        }
        if (ticket.reserved && reservations.get(ticket.feed).get(ticket.id) != ticket) {
            ticket.finished = true; return DailyPostQuota.Admission.EXCLUDED;
        }
        releaseInternal(ticket);
        return quota.displayed(ticket.feed, limit, ticket.id, false, ticket.kind);
    }
    public synchronized void cancel(Ticket ticket) {
        Objects.requireNonNull(ticket);
        if (!ticket.finished) releaseInternal(ticket);
    }
    private void releaseInternal(Ticket ticket) {
        if (ticket.reserved) reservations.get(ticket.feed).remove(ticket.id, ticket);
        ticket.finished = true;
    }
}
