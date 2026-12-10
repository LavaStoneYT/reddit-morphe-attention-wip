package app.morphe.extension.reddit.limits;

import android.content.SharedPreferences;

/** Atomic single-record SharedPreferences store; the caller must handle corruption fail-closed. */
public final class AndroidQuotaStore implements DailyPostQuota.Store {
    private static final String KEY = "quota_state_v1";
    private final SharedPreferences preferences;
    public AndroidQuotaStore(SharedPreferences preferences) {
        if (preferences == null) throw new IllegalArgumentException("preferences");
        this.preferences = preferences;
    }
    @Override public synchronized DailyPostQuota.State load() {
        if (!preferences.contains(KEY)) return null;
        try {
            String value = preferences.getString(KEY, null);
            if (value == null) throw new IllegalStateException("Missing quota record");
            return QuotaStateCodec.decode(value);
        } catch (ClassCastException e) { throw new IllegalStateException("Invalid quota record type", e); }
    }
    @Override public synchronized void save(DailyPostQuota.State value) {
        if (!preferences.edit().putString(KEY, QuotaStateCodec.encode(value)).commit())
            throw new IllegalStateException("Quota state could not be persisted");
    }
}
