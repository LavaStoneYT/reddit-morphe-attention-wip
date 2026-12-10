package app.morphe.extension.reddit.trigger;

import java.io.IOException;

/** Coarse, non-sensitive diagnostics; never expose media URLs, content or credentials. */
public final class MediaFailure extends IOException {
    public enum Reason { ORIGIN, DOWNLOAD, PREFIX_UNSUPPORTED, DECODE, PREPARE, TIMEOUT, SIZE, DURATION, LINKED_VIDEO_LONG }
    public final Reason reason;
    public MediaFailure(Reason reason) { super(reason.name()); this.reason = reason; }
}
