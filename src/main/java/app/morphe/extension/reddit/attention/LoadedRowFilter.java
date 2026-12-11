package app.morphe.extension.reddit.attention;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure loaded-page filtering primitive; not a Reddit hook or a visibility counter.
 * The adapter must identify EVERY content-bearing item, including nested content, and
 * use TRUSTED_DECORATION only when it can prove there is no content or click-through.
 * Verdicts must refer to immutable snapshots. Selection reserves/spends no quota.
 * An integration must wake/re-run the page on scan completion and on changes.
 */
public final class LoadedRowFilter {
    private LoadedRowFilter() {}
    public enum Type { CONTENT, TRUSTED_DECORATION, UNVERIFIABLE }
    public enum Verdict { CLEAR, PENDING, BLOCKED, FAILED }
    public record Identity(String id, String revision) {
        public Identity {
            if (id == null || id.isBlank() || revision == null || revision.isBlank())
                throw new IllegalArgumentException("content identity and immutable revision required");
        }
    }
    public record Classification(Type type, Identity identity) {
        public Classification {
            Objects.requireNonNull(type);
            if ((type == Type.CONTENT) != (identity != null))
                throw new IllegalArgumentException("identity only and always for content");
        }
        public static Classification content(String id, String revision) {
            return new Classification(Type.CONTENT, new Identity(id, revision));
        }
        public static Classification decoration() { return new Classification(Type.TRUSTED_DECORATION, null); }
        public static Classification unknown() { return new Classification(Type.UNVERIFIABLE, null); }
    }
    public interface Adapter<T> { Classification classify(T row); }
    public interface Decisions { Verdict screening(Identity item); boolean withinQuota(Identity item); }

    /**
     * Classifies the entire page before selection. Mixed revisions for one canonical
     * ID are all hidden: a verdict for one cannot clear the other. Missing, failed,
     * pending, conflicting or exceptional decisions are omitted without placeholders.
     * This does not imply that page entries cover comments or all render surfaces.
     */
    public static <T> List<T> filter(List<T> page, Adapter<T> adapter, Decisions decisions,
                                     boolean screeningEnabled, boolean quotaEnabled) {
        Objects.requireNonNull(page); Objects.requireNonNull(adapter); Objects.requireNonNull(decisions);
        if (!screeningEnabled && !quotaEnabled) return page; // Preserve native behavior exactly.
        List<Classification> classes = new ArrayList<>(page.size());
        Map<String, String> revisions = new HashMap<>();
        Map<String, Boolean> conflicts = new HashMap<>();
        for (T row : page) {
            Classification c;
            try { c = adapter.classify(row); }
            catch (RuntimeException failure) { c = Classification.unknown(); }
            if (c == null) c = Classification.unknown();
            classes.add(c);
            if (c.type() == Type.CONTENT) {
                Identity id = c.identity(); String prior = revisions.putIfAbsent(id.id(), id.revision());
                if (prior != null && !prior.equals(id.revision())) conflicts.put(id.id(), true);
            }
        }
        Map<Identity, Boolean> admitted = new HashMap<>();
        List<T> output = new ArrayList<>();
        for (int i = 0; i < page.size(); i++) {
            Classification c = classes.get(i);
            if (c.type() == Type.TRUSTED_DECORATION) { output.add(page.get(i)); continue; }
            if (c.type() != Type.CONTENT || conflicts.containsKey(c.identity().id())) continue;
            boolean allow = admitted.computeIfAbsent(c.identity(), id -> {
                try {
                    if (screeningEnabled && decisions.screening(id) != Verdict.CLEAR) return false;
                    return !quotaEnabled || decisions.withinQuota(id);
                } catch (RuntimeException failure) { return false; }
            });
            if (allow) output.add(page.get(i));
        }
        return List.copyOf(output);
    }
}
