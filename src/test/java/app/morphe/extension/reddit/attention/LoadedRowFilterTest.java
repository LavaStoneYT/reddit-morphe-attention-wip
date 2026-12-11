package app.morphe.extension.reddit.attention;

import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;

public class LoadedRowFilterTest {
    record Row(String name, LoadedRowFilter.Classification cls) {}
    private static Row content(String name, String id, String rev) {
        return new Row(name, LoadedRowFilter.Classification.content(id, rev));
    }
    private static Row decor(String name) { return new Row(name, LoadedRowFilter.Classification.decoration()); }
    @Test public void disabledPreservesExactNativeListAndDoesNotInspect() {
        List<Row> rows = Arrays.asList((Row)null, decor("section"));
        assertSame(rows, LoadedRowFilter.filter(rows, r->{throw new AssertionError();}, new LoadedRowFilter.Decisions(){
            public LoadedRowFilter.Verdict screening(LoadedRowFilter.Identity i){throw new AssertionError();}
            public boolean withinQuota(LoadedRowFilter.Identity i){throw new AssertionError();}
        },false,false));
    }
    @Test public void groupsAllRowsOfOneIdAndNeverCallsQuotaForPending() {
        var rows=List.of(decor("header"),content("a title","a","r1"), content("b title","b","r1"),
                content("a media","a","r1"), content("b media","b","r1"));
        Map<String,Integer> checked=new HashMap<>(),quota=new HashMap<>();
        var out=LoadedRowFilter.filter(rows, Row::cls,new LoadedRowFilter.Decisions(){
            public LoadedRowFilter.Verdict screening(LoadedRowFilter.Identity i){checked.merge(i.id(),1,Integer::sum);return i.id().equals("a")?LoadedRowFilter.Verdict.PENDING:LoadedRowFilter.Verdict.CLEAR;}
            public boolean withinQuota(LoadedRowFilter.Identity i){quota.merge(i.id(),1,Integer::sum);return true;}
        },true,true);
        assertEquals(List.of(rows.get(0),rows.get(2),rows.get(4)),out);
        assertEquals(Map.of("a",1,"b",1),checked);assertEquals(Map.of("b",1),quota);
    }
    @Test public void conflictsAndUnverifiableRowsDisappearEvenWithClearVerdicts() {
        var rows=List.of(content("first","a","r1"),content("new","a","r2"),
                content("other","b","r1"),new Row("unknown",LoadedRowFilter.Classification.unknown()));
        var out=LoadedRowFilter.filter(rows,Row::cls,new LoadedRowFilter.Decisions(){
            public LoadedRowFilter.Verdict screening(LoadedRowFilter.Identity i){return LoadedRowFilter.Verdict.CLEAR;}
            public boolean withinQuota(LoadedRowFilter.Identity i){return true;}
        },true,true);
        assertEquals(List.of(rows.get(2)),out);
    }
    @Test public void failedDecisionsAndAdapterFailuresAreNotClearance() {
        var rows=List.of(content("blocked","a","r"),content("throws","b","r"),content("bad classification","c","r"));
        var out=LoadedRowFilter.filter(rows,r->{if(r.name().startsWith("bad"))throw new IllegalStateException();return r.cls();},new LoadedRowFilter.Decisions(){
            public LoadedRowFilter.Verdict screening(LoadedRowFilter.Identity i){if(i.id().equals("a"))return LoadedRowFilter.Verdict.FAILED;throw new IllegalStateException();}
            public boolean withinQuota(LoadedRowFilter.Identity i){throw new AssertionError();}
        },true,true);
        assertTrue(out.isEmpty());
    }
    @Test public void independentQuotaAndFilterRespectEachOther() {
        var rows=List.of(content("one","a","r"),content("two","b","r"));
        var decisions=new LoadedRowFilter.Decisions(){
            public LoadedRowFilter.Verdict screening(LoadedRowFilter.Identity i){return i.id().equals("a")?LoadedRowFilter.Verdict.CLEAR:LoadedRowFilter.Verdict.BLOCKED;}
            public boolean withinQuota(LoadedRowFilter.Identity i){return i.id().equals("b");}
        };
        assertEquals(List.of(rows.get(0)),LoadedRowFilter.filter(rows,Row::cls,decisions,true,false));
        assertEquals(List.of(rows.get(1)),LoadedRowFilter.filter(rows,Row::cls,decisions,false,true));
        assertTrue(LoadedRowFilter.filter(rows,Row::cls,decisions,true,true).isEmpty());
    }
    @Test public void malformedIdentityRejectedAtBoundary() {
        assertThrows(IllegalArgumentException.class,()->LoadedRowFilter.Classification.content("a",""));
        assertThrows(IllegalArgumentException.class,()->LoadedRowFilter.Classification.content(" ","v"));
        assertThrows(IllegalArgumentException.class,()->new LoadedRowFilter.Classification(LoadedRowFilter.Type.CONTENT,null));
    }
}
