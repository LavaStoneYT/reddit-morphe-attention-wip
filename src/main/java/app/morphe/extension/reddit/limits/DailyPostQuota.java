package app.morphe.extension.reddit.limits;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Shared 16-hour windows; only a visible-post draw may spend either feed's quota. */
public final class DailyPostQuota {
    public static final long WINDOW_MILLIS = 16L * 60 * 60 * 1000;
    public enum Feed { HOME, SEARCH }
    public enum Kind { TEXT, MEDIA, UNKNOWN }
    public enum Admission { OFF, EXCLUDED, ALREADY_SEEN, DISPLAY, LAST, CLOSED }

    public record State(long windowStartMillis, Set<String> home, Set<String> search,
                        LocalDate animatedHomeDay, Set<String> homeText, Set<String> homeMedia,
                        Set<String> searchText, Set<String> searchMedia) {
        public State {
            home = Set.copyOf(home); search = Set.copyOf(search);
            homeText = subset(homeText, home); homeMedia = subset(homeMedia, home);
            searchText = subset(searchText, search); searchMedia = subset(searchMedia, search);
            if (!java.util.Collections.disjoint(homeText, homeMedia) || !java.util.Collections.disjoint(searchText, searchMedia))
                throw new IllegalArgumentException("Overlapping quota kinds");
        }
        public State(long start, Set<String> home, Set<String> search, LocalDate animatedHomeDay) {
            this(start, home, search, animatedHomeDay, Set.of(), Set.of(), Set.of(), Set.of());
        }
        private static Set<String> subset(Set<String> value, Set<String> ids) {
            var copy = new HashSet<>(value); copy.retainAll(ids); return Set.copyOf(copy);
        }
        public Set<String> ids(Feed feed) { return feed == Feed.HOME ? home : search; }
        public Set<String> text(Feed feed) { return feed == Feed.HOME ? homeText : searchText; }
        public Set<String> media(Feed feed) { return feed == Feed.HOME ? homeMedia : searchMedia; }
    }
    public interface Store { State load(); void save(State value); }
    private final Store store; private final LongSupplier now; private final Supplier<LocalDate> today; private State state;
    public DailyPostQuota(Store store, LongSupplier now, Supplier<LocalDate> today) {
        this.store = store; this.now = now; this.today = today;
    }
    private State current() {
        if (state == null) state = store.load();
        long time = now.getAsLong();
        if (state == null) set(new State(time, Set.of(), Set.of(), null));
        else if (time >= state.windowStartMillis() && time - state.windowStartMillis() >= WINDOW_MILLIS) {
            // Keep the original shared cadence even if several windows pass while the app is closed.
            long start = time - ((time - state.windowStartMillis()) % WINDOW_MILLIS);
            set(new State(start, Set.of(), Set.of(), state.animatedHomeDay()));
        }
        // If the wall clock moves backwards, retain the current window and counts.
        return state;
    }
    private void set(State updated) { store.save(updated); state = updated; }
    public synchronized State snapshot() { return current(); }
    public synchronized boolean exhausted(Feed feed, int limit) { return limit > 0 && current().ids(feed).size() >= limit; }
    public synchronized Admission displayed(Feed feed, int limit, String id, boolean filterHidden) {
        return displayed(feed, limit, id, filterHidden, Kind.UNKNOWN);
    }
    public synchronized Admission displayed(Feed feed, int limit, String id, boolean filterHidden, Kind kind) {
        State value = current();
        if (limit <= 0) return Admission.OFF;
        if (filterHidden || id == null || id.isEmpty()) return Admission.EXCLUDED;
        Set<String> before = value.ids(feed); boolean existing = before.contains(id);
        if (!existing && before.size() >= limit) return Admission.CLOSED;
        boolean unknownKind = !value.text(feed).contains(id) && !value.media(feed).contains(id);
        if (existing && (kind == null || kind == Kind.UNKNOWN || !unknownKind)) return Admission.ALREADY_SEEN;
        var ids = new HashSet<>(before); ids.add(id);
        var text = new HashSet<>(value.text(feed)); var media = new HashSet<>(value.media(feed));
        if (unknownKind && kind == Kind.TEXT) text.add(id); else if (unknownKind && kind == Kind.MEDIA) media.add(id);
        set(new State(value.windowStartMillis(), feed == Feed.HOME ? ids : value.home(), feed == Feed.SEARCH ? ids : value.search(),
                value.animatedHomeDay(), feed == Feed.HOME ? text : value.homeText(), feed == Feed.HOME ? media : value.homeMedia(),
                feed == Feed.SEARCH ? text : value.searchText(), feed == Feed.SEARCH ? media : value.searchMedia()));
        if (existing) return Admission.ALREADY_SEEN;
        return ids.size() == limit ? Admission.LAST : Admission.DISPLAY;
    }
    /** Animation remains once per local calendar day, independently of quota windows. */
    public synchronized boolean claimHomeAnimation(int limit) {
        State value = current(); LocalDate date = today.get();
        if (limit <= 0 || value.home().size() < limit || date.equals(value.animatedHomeDay())) return false;
        set(new State(value.windowStartMillis(), value.home(), value.search(), date, value.homeText(), value.homeMedia(), value.searchText(), value.searchMedia()));
        return true;
    }
}
