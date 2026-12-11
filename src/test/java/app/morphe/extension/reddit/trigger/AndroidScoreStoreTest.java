package app.morphe.extension.reddit.trigger;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class AndroidScoreStoreTest {
    static class Prefs {
        final Map<String,Object> data=new HashMap<>(); boolean fail;
        final SharedPreferences prefs=(SharedPreferences)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{SharedPreferences.class},(o,m,a)->{
            if(m.getName().equals("contains"))return data.containsKey(a[0]);
            if(m.getName().equals("getString"))return data.getOrDefault(a[0],a[1]);
            if(m.getName().equals("edit")) {
                Map<String,String> pending=new HashMap<>();
                return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{SharedPreferences.Editor.class},(ed,em,ea)->{
                    if(em.getName().equals("putString")){pending.put((String)ea[0],(String)ea[1]);return ed;}
                    if(em.getName().equals("commit")){if(fail)return false;data.putAll(pending);return true;}
                    throw new UnsupportedOperationException(em.getName());
                });
            }
            throw new UnsupportedOperationException(m.getName());
        });
    }
    @Test public void persistsIndependentRawScoresWithoutPlaintextKeys() {
        var p=new Prefs();var s=new AndroidScoreStore(p.prefs);
        s.put("post/private-id/question-one",.03);s.put("post/private-id/question-two",.31);
        var reloaded=new AndroidScoreStore(p.prefs);
        assertEquals(.03,reloaded.get("post/private-id/question-one"),0);
        assertEquals(.31,reloaded.get("post/private-id/question-two"),0);
        assertFalse(p.data.toString().contains("private-id"));assertFalse(p.data.toString().contains("question-one"));
        assertNull(reloaded.get("absent"));
    }
    @Test public void boundedEntriesEvictOldestAndRefreshOnWrite() {
        var p=new Prefs();var s=new AndroidScoreStore(p.prefs,2);
        s.put("one",.1);s.put("two",.2);s.put("one",.3);s.put("three",.4);
        assertEquals(.3,s.get("one"),0);assertNull(s.get("two"));assertEquals(.4,s.get("three"),0);
    }
    @Test public void corruptOrInvalidDataNeverActsAsClearance() {
        var p=new Prefs();var s=new AndroidScoreStore(p.prefs);
        assertThrows(IllegalArgumentException.class,()->s.put("a",Double.NaN));
        p.data.put("screening_scores_v1","{broken");
        assertThrows(IllegalStateException.class,()->s.get("a"));
        assertThrows(IllegalStateException.class,()->s.put("a",.2));
        p.data.put("screening_scores_v1",42);assertThrows(IllegalStateException.class,()->s.get("a"));
    }
    @Test public void failedCommitDoesNotReplaceExistingValue() {
        var p=new Prefs();var s=new AndroidScoreStore(p.prefs);s.put("one",.1);
        p.fail=true;assertThrows(IllegalStateException.class,()->s.put("one",.2));p.fail=false;
        assertEquals(.1,new AndroidScoreStore(p.prefs).get("one"),0);
    }
    @Test public void concurrentInstancesDoNotLoseEntries() throws Exception {
        var p=new Prefs();var a=new AndroidScoreStore(p.prefs);var b=new AndroidScoreStore(p.prefs);
        Thread t1=new Thread(()->{for(int i=0;i<20;i++)a.put("a"+i,.2);});
        Thread t2=new Thread(()->{for(int i=0;i<20;i++)b.put("b"+i,.3);});
        t1.start();t2.start();t1.join();t2.join();
        for(int i=0;i<20;i++){assertEquals(.2,a.get("a"+i),0);assertEquals(.3,a.get("b"+i),0);}
    }
}
