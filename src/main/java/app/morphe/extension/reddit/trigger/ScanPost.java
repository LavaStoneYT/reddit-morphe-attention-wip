package app.morphe.extension.reddit.trigger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.function.Function;

/** Small, immutable snapshot of *loaded* content. No network lookups of post IDs. */
public record ScanPost(String id, String text, List<Media> media, List<Link> links) {
    public enum Relation {
        QUOTE("Quoted post"), REPOST("Reposted post"), PARENT("Parent post");
        final String label;
        Relation(String label) { this.label = label; }
    }
    public record Link(Relation relation, String id) {}
    public enum Kind { IMAGE, VIDEO, GIF, LINKED_VIDEO }
    public record Media(String id, Kind kind, String url, long durationMs) {}

    public ScanPost {
        if (id == null || id.isEmpty() || text == null || media == null) {
            throw new IllegalArgumentException("Incomplete post representation");
        }
        media = List.copyOf(media);
        links = List.copyOf(links);
    }

    public record Part(String role, ScanPost post) {}

    public static final int MAX_COMPONENTS = 32;

    /** The same canonical post can be embedded as a quote and returned as a timeline row.
     *  Retain links from both representations rather than dropping a loaded branch. */
    public ScanPost merge(ScanPost other) {
        if (!id.equals(other.id)) throw new IllegalArgumentException("Mismatched post identity");
        var attachments = new LinkedHashSet<>(media);
        attachments.addAll(other.media);
        var relations = new LinkedHashSet<>(links);
        relations.addAll(other.links);
        return new ScanPost(id, text.equals(other.text) ? text : text + "\n" + other.text,
                new ArrayList<>(attachments), new ArrayList<>(relations));
    }

    /** Only follow loaded edges; preserve first encounter roles and guard cycles. */
    public static List<Part> closure(ScanPost root, Function<String, ScanPost> loaded) {
        Map<String, Part> result = new LinkedHashMap<>();
        ArrayDeque<Part> pending = new ArrayDeque<>();
        pending.add(new Part("Target post", root));
        while (!pending.isEmpty()) {
            Part part = pending.remove();
            if (result.putIfAbsent(part.post.id, part) != null) continue;
            if (result.size() > MAX_COMPONENTS) throw new IllegalStateException("Too many linked posts");
            for (Link link : part.post.links) enqueue(pending, link.relation.label, link.id, loaded);
        }
        return List.copyOf(result.values());
    }

    private static void enqueue(ArrayDeque<Part> q, String role, String id,
                                Function<String, ScanPost> loaded) {
        if (id == null) return;
        ScanPost part = loaded.apply(id);
        if (part != null && id.equals(part.id)) q.add(new Part(role, part));
    }
}
