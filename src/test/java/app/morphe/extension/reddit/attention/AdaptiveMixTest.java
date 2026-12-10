package app.morphe.extension.reddit.attention;

import static org.junit.Assert.*;
import static app.morphe.extension.reddit.limits.DailyPostQuota.Kind.*;
import static app.morphe.extension.reddit.attention.AdaptiveMix.Status.*;
import java.util.*;
import org.junit.Test;

public class AdaptiveMixTest {
    static AdaptiveMix.Candidate c(String id, app.morphe.extension.reddit.limits.DailyPostQuota.Kind k, AdaptiveMix.Status s) {
        return new AdaptiveMix.Candidate(id, k, s, s == CLEAR ? 1 : Long.MAX_VALUE);
    }
    static List<AdaptiveMix.Candidate> rows(int t, int m, AdaptiveMix.Status ms) {
        List<AdaptiveMix.Candidate> result = new ArrayList<>();
        for (int i=0;i<t;i++) result.add(c("t"+i,TEXT,CLEAR));
        for (int i=0;i<m;i++) result.add(c("m"+i,MEDIA,ms));
        return result;
    }
    static long num(Set<String> set,String p) { return set.stream().filter(x -> x.startsWith(p)).count(); }
    @Test public void baselineChangesWithEachFeedInsteadOfFixedRatios() {
        var a = new AdaptiveMix().plan(rows(10,30,CLEAR),Set.of(),0).included();
        assertEquals(2,num(a,"t")); assertEquals(6,num(a,"m"));
        var b = new AdaptiveMix().plan(rows(30,10,CLEAR),Set.of(),0).included();
        assertEquals(6,num(b,"t")); assertEquals(2,num(b,"m"));
    }
    @Test public void blockedInBaselineButNeverSelected() {
        var rows=rows(20,0,CLEAR); for(int i=0;i<20;i++) rows.add(c("b"+i,MEDIA,OTHER));
        var p=new AdaptiveMix().plan(rows,Set.of(),0); assertEquals(8,num(p.included(),"t"));
        assertEquals(0,num(p.included(),"b"));
    }
    @Test public void pendingReservesThenExpiresWithoutRevealing() {
        var a=new AdaptiveMix();var rows=rows(20,20,PENDING);
        var first=a.plan(rows,Set.of(),100); assertEquals(4,num(first.included(),"t")); assertEquals(4,num(first.included(),"m")); assertEquals(10000,first.nextWakeMs());
        var before=a.plan(rows,Set.of(),10099);assertEquals(4,num(before.included(),"m"));
        var after=a.plan(rows,Set.of(),10100);assertEquals(8,num(after.included(),"t"));assertEquals(0,num(after.included(),"m"));
        rows.set(20,c("m0",MEDIA,CLEAR)); var cleared=a.plan(rows,Set.of(),10101);assertTrue(cleared.included().contains("m0"));
    }
    @Test public void noMediaAllMediaSmallAndEmpty() {
        var a=new AdaptiveMix(); assertTrue(a.plan(List.of(),Set.of(),0).included().isEmpty());
        assertEquals(8,num(a.plan(rows(20,0,CLEAR),Set.of(),0).included(),"t"));
        assertEquals(8,num(a.plan(rows(0,20,CLEAR),Set.of(),0).included(),"m"));
        assertEquals(2,a.plan(rows(1,1,CLEAR),Set.of(),0).included().size());
    }
    @Test public void actualShownHistoryCorrectsTextOverrepresentation() {
        var a=new AdaptiveMix();for(int i=0;i<8;i++) a.shown("old"+i,TEXT);
        var selected=a.plan(rows(20,20,CLEAR),Set.of(),0).included();
        assertEquals(8,num(selected,"m"));assertEquals(0,num(selected,"t"));
    }
    @Test public void duplicateDoesNotDistortAndShownRemains() {
        var a=new AdaptiveMix(); var r=rows(10,10,CLEAR); for(int i=0;i<40;i++)r.add(r.get(0));
        var selected=a.plan(r,Set.of("t0"),0).included();assertTrue(selected.contains("t0"));
        assertEquals(4,num(selected,"m"));assertEquals(5,num(selected,"t"));
        assertTrue(a.shown("x",MEDIA));assertFalse(a.shown("x",TEXT));
    }
    @Test public void clearBeforePendingWithinType() {
        var r=rows(20,0,CLEAR); r.add(0,c("pending",TEXT,PENDING));
        var p=new AdaptiveMix().plan(r,Set.of(),0);assertFalse(p.included().contains("pending"));
    }
    @Test public void unknownDoesNotInventTextAndCannotBecomeClearThroughBalancing() {
        var r=new ArrayList<AdaptiveMix.Candidate>();r.add(c("clear",UNKNOWN,CLEAR));r.add(c("bad",UNKNOWN,OTHER));
        var p=new AdaptiveMix().plan(r,Set.of(),0);assertTrue(p.included().contains("clear"));assertFalse(p.included().contains("bad"));
    }
    @Test public void recentSampleAndHistoryAreBounded() {
        var r=rows(200,20,CLEAR); var a=new AdaptiveMix();for(int i=0;i<100;i++)a.shown("seen"+i,MEDIA);
        var p=a.plan(r,Set.of(),0);assertEquals(8,p.included().size());
    }
    @Test public void conflictsDoNotMakeAHiddenDuplicateVisible() {
        var r=List.of(c("same",MEDIA,CLEAR),c("same",MEDIA,OTHER));
        assertFalse(new AdaptiveMix().plan(r,Set.of(),0).included().contains("same"));
    }
    @Test public void smallQuotaReservesAgainstPendingWithoutSpending() {
        var a = new AdaptiveMix(); var r = rows(20,20,PENDING);
        var p = a.plan(r, Set.of(), Set.of(), 3, 0);
        assertEquals(1, num(p.included(), "t")); assertEquals(2, num(p.included(), "m"));
        var next = a.plan(r, Set.of("t0"), Set.of("t0","t1"), 1, 1);
        assertTrue(next.included().contains("t1"));
        assertTrue(num(next.included(), "m") <= 1);
    }
}
