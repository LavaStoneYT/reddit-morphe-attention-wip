package app.morphe.extension.reddit.limits;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import static org.junit.Assert.*;
import static app.morphe.extension.reddit.limits.DailyPostQuota.*;

public class AndroidQuotaStoreTest {
    static class FakePreferences {
        final Map<String,Object> values = new HashMap<>();
        final AtomicBoolean failWrite = new AtomicBoolean(false);
        final SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{SharedPreferences.class}, (p,m,a) -> {
            switch (m.getName()) {
                case "contains": return values.containsKey(a[0]);
                case "getString": if (!values.containsKey(a[0])) return a[1]; return (String) values.get(a[0]);
                case "edit":
                    Map<String,String> pending = new HashMap<>();
                    return Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{SharedPreferences.Editor.class}, (ep,em,ea) -> {
                        if (em.getName().equals("putString")) { pending.put((String)ea[0], (String)ea[1]); return ep; }
                        if (em.getName().equals("commit")) { if (failWrite.get()) return false; values.putAll(pending); return true; }
                        throw new UnsupportedOperationException(em.getName());
                    });
                default: throw new UnsupportedOperationException(m.getName());
            }
        });
    }
    @Test public void stateRoundTripsWithoutInventingLegacyCategory() {
        var original = new State(1000L, Set.of("old", "media"), Set.of("search"), LocalDate.of(2026,12,3), Set.of(), Set.of("media"), Set.of("search"), Set.of());
        assertEquals(original, QuotaStateCodec.decode(QuotaStateCodec.encode(original)));
        var f = new FakePreferences(); var store = new AndroidQuotaStore(f.prefs);
        assertNull(store.load()); store.save(original); assertEquals(original, new AndroidQuotaStore(f.prefs).load());
    }
    @Test public void recreationAndSharedBoundaryStayAtomic() {
        var f = new FakePreferences(); final long[] clock = {1000};
        var q = new DailyPostQuota(new AndroidQuotaStore(f.prefs), () -> clock[0], () -> LocalDate.of(2026,12,3));
        q.displayed(Feed.HOME, 1, "h", false, Kind.TEXT); q.displayed(Feed.SEARCH, 1, "s", false, Kind.MEDIA);
        clock[0] += DailyPostQuota.WINDOW_MILLIS;
        var second = new DailyPostQuota(new AndroidQuotaStore(f.prefs), () -> clock[0], () -> LocalDate.of(2026,12,4));
        assertTrue(second.snapshot().home().isEmpty()); assertTrue(second.snapshot().search().isEmpty());
        assertEquals(second.snapshot(), new AndroidQuotaStore(f.prefs).load());
    }
    @Test public void corruptDataNeverSilentlyResetsQuota() {
        var f = new FakePreferences(); f.values.put("quota_state_v1", "{not valid");
        assertThrows(IllegalStateException.class, () -> new AndroidQuotaStore(f.prefs).load());
        f.values.put("quota_state_v1", 42);
        assertThrows(IllegalStateException.class, () -> new AndroidQuotaStore(f.prefs).load());
        String inconsistent = "{\"schema\":1,\"window\":3,\"home\":[],\"search\":[],\"homeText\":[\"x\"],\"homeMedia\":[],\"searchText\":[],\"searchMedia\":[]}";
        assertThrows(IllegalStateException.class, () -> QuotaStateCodec.decode(inconsistent));
    }
    @Test public void failedCommitDoesNotAdvanceEngineInMemory() {
        var f = new FakePreferences();
        var q = new DailyPostQuota(new AndroidQuotaStore(f.prefs), () -> 1000L, () -> LocalDate.of(2026,12,3));
        q.snapshot(); f.failWrite.set(true);
        assertThrows(IllegalStateException.class, () -> q.displayed(Feed.HOME, 1, "h", false));
        f.failWrite.set(false); assertTrue(q.snapshot().home().isEmpty());
        assertEquals(Admission.LAST, q.displayed(Feed.HOME, 1, "h", false));
    }
}
