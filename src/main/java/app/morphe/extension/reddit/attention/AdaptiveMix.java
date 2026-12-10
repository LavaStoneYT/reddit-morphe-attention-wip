package app.morphe.extension.reddit.attention;

import app.morphe.extension.reddit.limits.DailyPostQuota.Kind;
import java.util.*;

/** Best-effort balance of a finite loaded feed; never makes a safety decision. */
final class AdaptiveMix {
    static final int SAMPLE = 128, HISTORY = 64, LOOKAHEAD = 8;
    static final long MAX_WAIT_MS = 10_000;
    enum Status { CLEAR, PENDING, OTHER }
    record Candidate(String id, Kind kind, Status status, long clearOrder) {}
    record Plan(Set<String> included, long nextWakeMs) {}
    private final LinkedHashMap<String, Kind> shown = new LinkedHashMap<>();
    private final Map<String, Long> pendingSince = new HashMap<>();

    synchronized boolean shown(String id, Kind kind) {
        if (id == null || id.isEmpty() || shown.containsKey(id)) return false;
        shown.put(id, kind == null ? Kind.UNKNOWN : kind);
        while (shown.size() > HISTORY) shown.remove(shown.keySet().iterator().next());
        return true;
    }

    synchronized Plan plan(List<Candidate> input, Set<String> everShown, long now) {
        return plan(input, everShown, Set.of(), LOOKAHEAD, now);
    }
    synchronized Plan plan(List<Candidate> input, Set<String> everShown, Set<String> alreadyCounted, int slots, long now) {
        // Keep only the most recent loaded occurrence of each post. An ambiguous or
        // unavailable classification is never treated as text in the baseline.
        LinkedHashMap<String, Candidate> unique = new LinkedHashMap<>();
        for (Candidate c : input) {
            if (c.id() == null || c.id().isEmpty()) continue;
            Candidate old = unique.get(c.id());
            if (old == null) unique.put(c.id(), c);
            else if (old.kind() != c.kind() || old.status() != c.status())
                unique.put(c.id(), new Candidate(c.id(), Kind.UNKNOWN, Status.OTHER, Long.MAX_VALUE));
        }
        List<Kind> classified = new ArrayList<>();
        for (Candidate c : unique.values()) if (c.kind() == Kind.TEXT || c.kind() == Kind.MEDIA) classified.add(c.kind());
        int sampleText = 0, sampleMedia = 0;
        for (int i = Math.max(0, classified.size() - SAMPLE); i < classified.size(); i++) {
            if (classified.get(i) == Kind.TEXT) sampleText++; else sampleMedia++;
        }
        List<Candidate> text = new ArrayList<>(), media = new ArrayList<>();
        Set<String> keep = new LinkedHashSet<>(everShown), pendingNow = new HashSet<>();
        keep.addAll(alreadyCounted);
        long nextWake = Long.MAX_VALUE;
        for (Candidate c : unique.values()) {
            if (everShown.contains(c.id()) || alreadyCounted.contains(c.id())) continue;
            if (c.status() == Status.PENDING) {
                pendingNow.add(c.id());
                long since = pendingSince.computeIfAbsent(c.id(), key -> now);
                long elapsed = now >= since ? now - since : 0;
                if (elapsed >= MAX_WAIT_MS) continue;
                nextWake = Math.min(nextWake, Math.max(1, MAX_WAIT_MS - elapsed));
            } else if (c.status() != Status.CLEAR) continue;
            if (c.kind() == Kind.MEDIA) media.add(c);
            else if (c.kind() == Kind.TEXT) text.add(c);
            else if (c.status() == Status.CLEAR) keep.add(c.id());
        }
        pendingSince.keySet().retainAll(pendingNow);
        // Clear candidates first, then pending; preserve stable completion order within type.
        Comparator<Candidate> order = Comparator.comparingInt((Candidate c) -> c.status() == Status.CLEAR ? 0 : 1)
                .thenComparingLong(Candidate::clearOrder);
        text.sort(order); media.sort(order);
        int shownText = 0, shownMedia = 0;
        for (Kind k : shown.values()) { if (k == Kind.TEXT) shownText++; else if (k == Kind.MEDIA) shownMedia++; }
        int count = Math.min(Math.max(0, Math.min(LOOKAHEAD, slots)), text.size() + media.size());
        int totalSample = sampleText + sampleMedia;
        // No classified sample: do not invent a preference.
        double fraction = totalSample == 0 ? 0.5 : (double) sampleMedia / totalSample;
        int idealMedia = (int) Math.round((shownText + shownMedia + count) * fraction) - shownMedia;
        int mediaCount = Math.min(media.size(), Math.max(0, Math.min(count, idealMedia)));
        int textCount = Math.min(text.size(), count - mediaCount);
        // When a category cannot fill its share, let the other proceed.
        int unfilled = count - textCount - mediaCount;
        int extraMedia = Math.min(unfilled, media.size() - mediaCount);
        mediaCount += extraMedia; unfilled -= extraMedia;
        textCount += Math.min(unfilled, text.size() - textCount);
        for (int i = 0; i < textCount; i++) keep.add(text.get(i).id());
        for (int i = 0; i < mediaCount; i++) keep.add(media.get(i).id());
        return new Plan(Set.copyOf(keep), nextWake);
    }
}
