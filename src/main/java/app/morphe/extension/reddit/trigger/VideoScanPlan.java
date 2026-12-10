package app.morphe.extension.reddit.trigger;

import java.io.IOException;
import java.util.List;

public final class VideoScanPlan {
    private VideoScanPlan() {}

    public static final String STANDARD = "porn";
    public static final String START = "start";
    public static final long MAX_SECTION_MS = 60_000;
    public record Section(long startMs, long endMs, boolean askStart) {
        public List<String> questions() {
            return askStart ? List.of(STANDARD, START) : List.of(STANDARD);
        }
    }

    public static List<Section> forDuration(long durationMs) throws IOException {
        if (durationMs <= 0) throw new IOException("Unknown video duration");
        long seconds = Math.round(durationMs / 1000.0);
        boolean split = seconds > 60;
        if (!split) return List.of(new Section(0, Math.min(durationMs, MAX_SECTION_MS), false));
        boolean extra = seconds == 120 || durationMs >= 2 * MAX_SECTION_MS;
        return List.of(new Section(0, MAX_SECTION_MS, extra),
                new Section(MAX_SECTION_MS, Math.min(durationMs, 2 * MAX_SECTION_MS), extra));
    }

    public static String sectionKey(String mediaKey, Section section, String question) {
        if (!section.questions().contains(question)) throw new IllegalArgumentException("Invalid question");
        return mediaKey + "/video/" + section.startMs + "/" + section.endMs + "/" + question;
    }
}
