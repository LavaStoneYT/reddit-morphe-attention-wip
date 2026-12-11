package app.morphe.extension.reddit.trigger;
/** TEST-ONLY verdict ABI stub; no scanner or model implementation. */
public final class TriggerScanner {
    public interface Scores { Double get(String key); void put(String key,double probability); }
    public record Verdict(boolean localHit,double maximum) {
        public boolean hides(double threshold) { return localHit || (maximum >= 0 && maximum >= threshold); }
    }
}
