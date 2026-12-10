package app.piko.quotaprobe;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.SharedPreferences;
import android.os.Bundle;
import java.time.LocalDate;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import app.morphe.extension.reddit.limits.AndroidQuotaStore;
import app.morphe.extension.reddit.limits.DailyPostQuota;

/** Isolated real SharedPreferences probe, not Reddit UI or end-to-end testing. */
public final class QuotaWindowProbe extends Instrumentation {
    public void onCreate(Bundle b) { super.onCreate(b); start(); }
    private static void check(boolean condition,String why) { if (!condition) throw new AssertionError(why); }
    @Override public void onStart() {
        Bundle out = new Bundle();
        try {
            SharedPreferences prefs = getTargetContext().getSharedPreferences("reddit_quota_probe",0);
            check(prefs.edit().clear().commit(), "clear failed");
            AtomicLong clock = new AtomicLong(100000);
            DailyPostQuota q = new DailyPostQuota(new AndroidQuotaStore(prefs), clock::get, () -> LocalDate.of(2026,12,3));
            check(q.displayed(DailyPostQuota.Feed.HOME,1,"h",false,DailyPostQuota.Kind.TEXT)==DailyPostQuota.Admission.LAST,"home admission");
            check(q.displayed(DailyPostQuota.Feed.SEARCH,1,"s",false,DailyPostQuota.Kind.MEDIA)==DailyPostQuota.Admission.LAST,"search admission");
            DailyPostQuota restored = new DailyPostQuota(new AndroidQuotaStore(prefs), clock::get, () -> LocalDate.of(2026,12,3));
            check(restored.snapshot().home().equals(Set.of("h")) && restored.snapshot().search().equals(Set.of("s")),"reload lost counts");
            clock.addAndGet(DailyPostQuota.WINDOW_MILLIS - 1);
            check(restored.exhausted(DailyPostQuota.Feed.HOME,1),"premature reset");
            clock.incrementAndGet();
            check(restored.snapshot().home().isEmpty() && restored.snapshot().search().isEmpty(),"joint reset failed");
            check(new AndroidQuotaStore(prefs).load().home().isEmpty(),"joint reset was not persisted");
            check(prefs.edit().putString("quota_state_v1","bad").commit(),"corrupt fixture write");
            boolean rejected=false;try { new AndroidQuotaStore(prefs).load(); } catch (IllegalStateException e) { rejected=true; }
            check(rejected,"corrupt state incorrectly treated as empty");
            prefs.edit().clear().commit();
            out.putString("stream","\nPASS actual Android SharedPreferences: new-store reload, shared boundary, durable reset, corrupt record rejection\n");
            finish(Activity.RESULT_OK,out);
        } catch(Throwable error) {
            out.putString("stream","\nFAIL "+error+"\n"); finish(Activity.RESULT_CANCELED,out);
        }
    }
}
