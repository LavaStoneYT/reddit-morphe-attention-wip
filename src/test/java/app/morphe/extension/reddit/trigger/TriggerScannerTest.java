package app.morphe.extension.reddit.trigger;

import static app.morphe.extension.reddit.trigger.ScanPost.Kind.*;
import static app.morphe.extension.reddit.trigger.ScanPost.Relation.*;
import static app.morphe.extension.reddit.trigger.VideoScanPlan.*;
import static org.junit.Assert.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

/** Regressions: same-ID repost hides a distinct quote, cache loses per-section scores, or local hits leak. */
public class TriggerScannerTest {
    private final Map<String, Double> scores = new HashMap<>();
    private final List<VideoScanPlan.Section> sections = new ArrayList<>();
    private final List<String> requests = new ArrayList<>();
    private int images, videos, closed;
    private static final String EXPLICIT_TERM = "pornography"; // text-only lexicon fixture

    private TriggerScanner scanner(TriggerScanner.Models models) {
        var cache = new TriggerScanner.Scores() {
            public Double get(String k) { return scores.get(k); }
            public void put(String k, double p) { scores.put(k, p); }
        };
        var media = new TriggerScanner.MediaSource() {
            public long duration(ScanPost.Media m) { return m.durationMs(); }
            public TriggerScanner.Payload image(ScanPost.Media m) {
                images++;
                return new TriggerScanner.Payload("image/jpeg", new byte[]{1});
            }
            public Video video(ScanPost.Media m) {
                videos++;
                return new Video() {
                    public long durationMs() { return m.durationMs(); }
                    public TriggerScanner.Payload section(VideoScanPlan.Section plan) {
                        sections.add(plan);
                        return new TriggerScanner.Payload("video/mp4", new byte[]{(byte) (plan.startMs() > 0 ? 2 : 1)});
                    }
                    public void close() { closed++; }
                };
            }
        };
        return new TriggerScanner((text, mediaItem, questions) -> {
            requests.add(text);
            return models.decide(text, mediaItem, questions);
        }, media, cache);
    }

    @Test public void fullyLoadedQuoteRepostParentGraphIsLocalBeforeProviderOrDownload() throws Exception {
        ScanPost root = new ScanPost("9", "Ordinary caption", List.of(new ScanPost.Media("image", IMAGE, "test", 0)),
                List.of(new ScanPost.Link(QUOTE, "8"), new ScanPost.Link(REPOST, "7")));
        ScanPost duplicateWrapper = new ScanPost("9", root.text(), List.of(), List.of(new ScanPost.Link(QUOTE, "6")));
        ScanPost quote = new ScanPost("8", "Cairo weather", List.of(), List.of(new ScanPost.Link(PARENT, "9")));
        ScanPost repost = new ScanPost("7", "A blue square", List.of(), List.of(new ScanPost.Link(PARENT, "5")));
        ScanPost secondQuote = new ScanPost("6", "Light blue", List.of(), List.of());
        ScanPost parent = new ScanPost("5", EXPLICIT_TERM, List.of(), List.of());
        var posts = Map.of("9", root.merge(duplicateWrapper), "8", quote, "7", repost, "6", secondQuote, "5", parent);
        var closure = ScanPost.closure(posts.get("9"), posts::get);
        assertEquals(List.of("9", "8", "7", "6", "5"), closure.stream().map(p -> p.post().id()).toList());
        var verdict = scanner((t, m, q) -> { throw new AssertionError("local hit sent data"); }).scan(posts.get("9"), posts::get);
        assertTrue(verdict.localHit());
        assertEquals(0, images + videos + requests.size() + scores.size());
    }

    @Test public void everyMediaDecisionIsCachedWithItsOwnPartAndQuestions() throws Exception {
        var root = new ScanPost("s", "A blue square", List.of(new ScanPost.Media("i", IMAGE, "test", 0),
                new ScanPost.Media("v", VIDEO, "test", 119_750)), List.of(new ScanPost.Link(PARENT, "not-loaded")));
        var s = scanner((t, m, q) -> m != null && m.mimeType().startsWith("video")
                ? Map.of(STANDARD, .031, START, m.bytes()[0] == 2 ? .16 : .021)
                : Map.of(STANDARD, .03));
        var verdict = s.scan(root, id -> null);
        assertEquals(.16, verdict.maximum(), 0);
        assertTrue(verdict.hides(.16));
        assertFalse(verdict.hides(.17));
        assertEquals(List.of(new Section(0, 60_000, true), new Section(60_000, 119_750, true)), sections);
        assertEquals(6, scores.size());
        assertEquals(verdict, s.scan(root, id -> null));
        assertEquals(4, requests.size()); // provider results reused
        assertEquals(2, images); // bytes re-read to verify content identity
        assertEquals(2, videos);
        assertEquals(2, closed);
    }

    @Test public void linkedVideoPolicyBlocksLongAndScreensShort() throws Exception {
        var s=scanner((text,payload,q)-> Map.of(STANDARD,.02, START,.03));
        var shortPost=new ScanPost("short-link","ordinary",List.of(new ScanPost.Media("cv",LINKED_VIDEO,"url",41_819)),List.of());
        assertEquals(.02,s.scan(shortPost,id->null).maximum(),0); assertEquals(1,videos);
        var longPost=new ScanPost("long-link","ordinary",List.of(new ScanPost.Media("cl",LINKED_VIDEO,null,120_000)),List.of());
        var err=assertThrows(MediaFailure.class,()->s.scan(longPost,id->null));
        assertEquals(MediaFailure.Reason.LINKED_VIDEO_LONG,err.reason); assertEquals(1,videos);
    }

    @Test public void unknownLinkedDurationIsCheckedEvenInLongOrdinaryGraph() throws Exception {
        int[] probes={0},calls={0}; var cache=new HashMap<String,Double>();
        var scores=new TriggerScanner.Scores(){public Double get(String k){return cache.get(k);}public void put(String k,double v){cache.put(k,v);}};
        var media=new TriggerScanner.MediaSource(){public long duration(ScanPost.Media m){probes[0]++;return 120_000;}public TriggerScanner.Payload image(ScanPost.Media m){throw new AssertionError();}public Video video(ScanPost.Media m){throw new AssertionError();}};
        var s=new TriggerScanner((t,p,q)->{calls[0]++;return Map.of(STANDARD,.01);},media,scores);
        var root=new ScanPost("mixed","ordinary",List.of(new ScanPost.Media("a",VIDEO,null,120_000),new ScanPost.Media("b",LINKED_VIDEO,"url",0)),List.of());
        var ex=assertThrows(MediaFailure.class,()->s.scan(root,id->null));assertEquals(MediaFailure.Reason.LINKED_VIDEO_LONG,ex.reason); assertEquals(2,probes[0]);assertEquals(0,calls[0]);
    }

    @Test public void shortClaimedLinkedVideoStillNeedsVerifiedDuration() throws Exception {
        int[] probes={0}; var store=new TriggerScanner.Scores(){public Double get(String k){return null;}public void put(String k,double v){}};
        var media=new TriggerScanner.MediaSource(){public long duration(ScanPost.Media m){probes[0]++;return 120_000;}public TriggerScanner.Payload image(ScanPost.Media m){throw new AssertionError();}public Video video(ScanPost.Media m){throw new AssertionError();}};
        var s=new TriggerScanner((t,p,q)->{throw new AssertionError("provider called");},media,store);
        var post=new ScanPost("p","ordinary",List.of(new ScanPost.Media("v",LINKED_VIDEO,"url",119_999)),List.of());
        var ex=assertThrows(MediaFailure.class,()->s.scan(post,id->null));assertEquals(MediaFailure.Reason.LINKED_VIDEO_LONG,ex.reason);assertEquals(1,probes[0]);
    }

    @Test public void shortFeedClaimRequiresGraphWidePreflightBeforeSendingImages() throws Exception {
        int[] providerCalls = {0}, images = {0}, videos = {0}, probes = {0};
        var store = new TriggerScanner.Scores() { public Double get(String k) { return null; } public void put(String k, double v) {} };
        var media = new TriggerScanner.MediaSource() {
            public long duration(ScanPost.Media m) { probes[0]++; return 120_000; }
            public TriggerScanner.Payload image(ScanPost.Media m) { images[0]++; return new TriggerScanner.Payload("image/jpeg", new byte[]{1}); }
            public Video video(ScanPost.Media m) { videos[0]++; throw new AssertionError("long video opened"); }
        };
        var scanner = new TriggerScanner((t, payload, qs) -> {
            providerCalls[0]++; assertNull("long graph must send only text", payload); return Map.of(STANDARD, .02);
        }, media, store);
        var post = new ScanPost("p", "ordinary", List.of(new ScanPost.Media("i", IMAGE, "fixture", 0),
                new ScanPost.Media("v", VIDEO, "fixture", 119_999)), List.of());
        assertEquals(.02, scanner.scan(post, id -> null).maximum(), 0);
        assertEquals(1, probes[0]); assertEquals(1, providerCalls[0]); assertEquals(0, images[0] + videos[0]);
    }
    @Test public void failedDurationPreflightStartsNoProviderOrMediaWork() throws Exception {
        int[] calls = {0};
        var store = new TriggerScanner.Scores() { public Double get(String k) { return null; } public void put(String k, double v) {} };
        var media = new TriggerScanner.MediaSource() {
            public long duration(ScanPost.Media m) throws IOException { throw new IOException("unverified duration"); }
            public TriggerScanner.Payload image(ScanPost.Media m) { calls[0]++; return null; }
            public Video video(ScanPost.Media m) { calls[0]++; return null; }
        };
        var scanner = new TriggerScanner((t, payload, qs) -> { calls[0]++; return Map.of(STANDARD, .01); }, media, store);
        var post = new ScanPost("p", "ordinary", List.of(new ScanPost.Media("i", IMAGE, "fixture", 0),
                new ScanPost.Media("v", VIDEO, "fixture", 119_999)), List.of());
        assertThrows(IOException.class, () -> scanner.scan(post, id -> null)); assertEquals(0, calls[0]);
    }

    @Test public void measuredLongOrUnknownDurationNeverProducesVideoSections() throws Exception {
        for (var kind : List.of(VIDEO, LINKED_VIDEO)) for (long actual : new long[]{0, 120_000, 120_500}) {
            int[] clips = {0}, mediaRequests = {0}, closed = {0};
            var store = new TriggerScanner.Scores() { public Double get(String k) { return null; } public void put(String k, double v) {} };
            var media = new TriggerScanner.MediaSource() {
                public long duration(ScanPost.Media m) { return 119_999; }
                public TriggerScanner.Payload image(ScanPost.Media m) { throw new AssertionError(); }
                public Video video(ScanPost.Media m) { return new Video() {
                    public long durationMs() { return actual; }
                    public TriggerScanner.Payload section(Section s) { clips[0]++; return new TriggerScanner.Payload("video/mp4", new byte[]{1}); }
                    public void close() { closed[0]++; }
                }; }
            };
            var scanner = new TriggerScanner((t, payload, qs) -> {
                if (payload != null) mediaRequests[0]++;
                return Map.of(STANDARD, .01, START, .01);
            }, media, store);
            var post = new ScanPost("p", "ordinary", List.of(new ScanPost.Media("v", kind, "fixture", 119_999)), List.of());
            var failure = assertThrows(MediaFailure.class, () -> scanner.scan(post, id -> null));
            assertEquals(actual > 0 && kind == LINKED_VIDEO ? MediaFailure.Reason.LINKED_VIDEO_LONG : MediaFailure.Reason.DURATION, failure.reason);
            assertEquals(0, clips[0]); assertEquals(0, mediaRequests[0]); assertEquals(1, closed[0]);
        }
    }

    @Test public void unknownLinkedShortIsScreenedAndFailureDoesNotClear() throws Exception {
        int[] probes={0},clips={0},calls={0}; var cache=new HashMap<String,Double>();
        var scores=new TriggerScanner.Scores(){public Double get(String k){return cache.get(k);}public void put(String k,double v){cache.put(k,v);}};
        var media=new TriggerScanner.MediaSource(){
            public long duration(ScanPost.Media m) throws IOException {probes[0]++; if(m.url().equals("bad"))throw new IOException("metadata"); return 1000;}
            public TriggerScanner.Payload image(ScanPost.Media m){throw new AssertionError();}
            public Video video(ScanPost.Media m){clips[0]++;return new Video(){public long durationMs(){return 1000;}public TriggerScanner.Payload section(Section section){return new TriggerScanner.Payload("video/mp4",new byte[]{1});}public void close(){}};}
        };
        var s=new TriggerScanner((t,p,q)->{calls[0]++;return Map.of(STANDARD,.01);},media,scores);
        var bad=new ScanPost("bad","ordinary",List.of(new ScanPost.Media("x",LINKED_VIDEO,"bad",0)),List.of());
        assertThrows(IOException.class,()->s.scan(bad,id->null));assertEquals(0,calls[0]);assertEquals(0,clips[0]);
        var ok=new ScanPost("ok","ordinary",List.of(new ScanPost.Media("y",LINKED_VIDEO,"url",0)),List.of());
        assertEquals(.01,s.scan(ok,id->null).maximum(),0);assertEquals(1,clips[0]);assertEquals(2,calls[0]);
    }

    @Test public void longVideoScreensGraphTextButNeverSendsAnyMedia() throws Exception {
        var root = new ScanPost("long", "ordinary", List.of(new ScanPost.Media("v", VIDEO, null, 120_000)), List.of(new ScanPost.Link(QUOTE,"quote")));
        var quote = new ScanPost("quote", "blue sky", List.of(new ScanPost.Media("img", IMAGE, "test", 0)), List.of());
        var s = scanner((text, payload, questions) -> {
            assertNull("long graph must send text only", payload);
            return Map.of(STANDARD, text.contains("blue sky") ? .16 : .02);
        });
        var verdict = s.scan(root, id -> id.equals("quote") ? quote : null);
        assertFalse(verdict.localHit()); assertEquals(.16, verdict.maximum(), 0);
        assertTrue(verdict.hides(.16)); assertFalse(verdict.hides(.17));
        assertEquals(0, videos + images); assertEquals(2, requests.size());
        s.scan(root, id -> id.equals("quote") ? quote : null);
        assertEquals("text results cached", 2, requests.size());
        var badQuote = new ScanPost("quote", EXPLICIT_TERM, List.of(), List.of());
        assertTrue(s.scan(root, id -> badQuote).localHit());
        assertEquals("local match makes no additional request", 2, requests.size());
    }

    @Test public void longGraphTextFailureIsNotAClearance() throws Exception {
        var root = new ScanPost("long", "ordinary", List.of(new ScanPost.Media("v", VIDEO, null, 120_000)), List.of());
        var s = scanner((text,payload,questions) -> { assertNull(payload); throw new IOException("provider failed"); });
        assertThrows(IOException.class, () -> s.scan(root, id -> null));
        assertEquals(0, videos + images); assertEquals(0, scores.size());
    }

    @Test public void unknownVideoLengthIsResolvedBeforeAnyModelOrMediaRequest() throws Exception {
        var cache = new HashMap<String,Double>(); int[] probes={0}, downloads={0}, modelCalls={0};
        var store = new TriggerScanner.Scores(){public Double get(String k){return cache.get(k);} public void put(String k,double p){cache.put(k,p);}};
        var source = new TriggerScanner.MediaSource(){
            public long duration(ScanPost.Media m) throws IOException { probes[0]++; if(m.url().equals("bad"))throw new IOException("bad metadata");return m.url().equals("long")?120_000:1_000; }
            public TriggerScanner.Payload image(ScanPost.Media m){downloads[0]++;return new TriggerScanner.Payload("image/jpeg",new byte[]{1});}
            public Video video(ScanPost.Media m){downloads[0]++;return new Video(){public long durationMs(){return 1000;}public TriggerScanner.Payload section(Section section){return new TriggerScanner.Payload("video/mp4",new byte[]{1});}public void close(){}};}
        };
        var s=new TriggerScanner((text,data,q)->{modelCalls[0]++;return Map.of(STANDARD,.02);},source,store);
        var longPost = new ScanPost("p","ordinary",List.of(new ScanPost.Media("i",IMAGE,"image",0),new ScanPost.Media("v",VIDEO,"long",0)),List.of());
        assertEquals(.02,s.scan(longPost,id->null).maximum(),0); assertEquals(1,probes[0]); assertEquals(0,downloads[0]); assertEquals(1,modelCalls[0]);
        s.scan(longPost,id->null); assertEquals(2,probes[0]); assertEquals(1,modelCalls[0]);
        var bad=new ScanPost("bad","ordinary",List.of(new ScanPost.Media("v2",VIDEO,"bad",0)),List.of());
        assertThrows(IOException.class,()->s.scan(bad,id->null)); assertEquals(0,downloads[0]); assertEquals(1,modelCalls[0]);
        var shortPost=new ScanPost("short","ordinary",List.of(new ScanPost.Media("v3",VIDEO,"short",0)),List.of());
        assertEquals(.02,s.scan(shortPost,id->null).maximum(),0); assertEquals(1,downloads[0]); assertEquals(3,modelCalls[0]);
        assertEquals(4,probes[0]);s.scan(shortPost,id->null);assertEquals(5,probes[0]);
        var localHit=new ScanPost("hit",EXPLICIT_TERM,List.of(new ScanPost.Media("v4",VIDEO,"bad",0)),List.of());
        assertTrue(s.scan(localHit,id->null).localHit());assertEquals(5,probes[0]);
    }

    @Test public void aKnownLongQuoteMakesTheWholeGraphTextOnly() throws Exception {
        var root=new ScanPost("r","ordinary",List.of(new ScanPost.Media("image",IMAGE,"photo",0)),List.of(new ScanPost.Link(QUOTE,"q")));
        var quote=new ScanPost("q","ordinary",List.of(new ScanPost.Media("v",VIDEO,null,500_000)),List.of());
        var result=scanner((t,m,q)->{assertNull(m);return Map.of(STANDARD,.05);}).scan(root,id->quote);
        assertEquals(.05,result.maximum(),0); assertEquals(0,images+videos); assertEquals(2,requests.size());
    }

    @Test public void longClaimDoesNotExcuseUnknownDurationInTheSameGraph() throws Exception {
        var post=new ScanPost("p","ordinary",List.of(new ScanPost.Media("a",VIDEO,"unknown",0),new ScanPost.Media("b",VIDEO,null,120_000)),List.of());
        var scan=scanner((t,m,q)->{throw new AssertionError("provider called without verified graph");});
        assertThrows(MediaFailure.class, () -> scan.scan(post,id->null));
        assertEquals(0,videos+images);
    }

    @Test public void claimedLongButVerifiedShortMustScreenTheActualVideo() throws Exception {
        int[] probe={0}, clips={0}, mediaCalls={0};
        var store=new TriggerScanner.Scores(){public Double get(String k){return null;} public void put(String k,double v){}};
        var source=new TriggerScanner.MediaSource(){
            public long duration(ScanPost.Media m){probe[0]++;return 1000;}
            public TriggerScanner.Payload image(ScanPost.Media m){throw new AssertionError();}
            public Video video(ScanPost.Media m){clips[0]++;return new Video(){
                public long durationMs(){return 1000;}
                public TriggerScanner.Payload section(Section s){return new TriggerScanner.Payload("video/mp4",new byte[]{1});}
                public void close(){}
            };}
        };
        var scan=new TriggerScanner((t,p,q)->{if(p!=null)mediaCalls[0]++;return Map.of(STANDARD,.02);},source,store);
        var post=new ScanPost("p","ordinary",List.of(new ScanPost.Media("v",VIDEO,"fixture",120_000)),List.of());
        assertEquals(.02,scan.scan(post,id->null).maximum(),0);
        assertEquals(1,probe[0]);assertEquals(1,clips[0]);assertEquals(1,mediaCalls[0]);
    }

    @Test public void claimedLongButUnverifiedDoesNotClearOrContactProvider() throws Exception {
        int[] calls={0};
        var store=new TriggerScanner.Scores(){public Double get(String k){return null;} public void put(String k,double v){}};
        var source=new TriggerScanner.MediaSource(){
            public long duration(ScanPost.Media m)throws IOException{throw new IOException("unverified");}
            public TriggerScanner.Payload image(ScanPost.Media m){throw new AssertionError();}
            public Video video(ScanPost.Media m){throw new AssertionError();}
        };
        var scan=new TriggerScanner((t,p,q)->{calls[0]++;return Map.of(STANDARD,.02);},source,store);
        var post=new ScanPost("p","ordinary",List.of(new ScanPost.Media("v",VIDEO,"fixture",120_000)),List.of());
        assertThrows(IOException.class,()->scan.scan(post,id->null));assertEquals(0,calls[0]);
    }

    @Test public void videoSectionsOverlapPreparationAndAllRequestsFinishBeforeSlotRelease() throws Exception {
        var executor = java.util.concurrent.Executors.newFixedThreadPool(3);
        var caller = java.util.concurrent.Executors.newSingleThreadExecutor();
        var first = new java.util.concurrent.CountDownLatch(1);
        var secondPrepared = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var closed = new java.util.concurrent.atomic.AtomicBoolean();
        var db = new java.util.concurrent.ConcurrentHashMap<String, Double>();
        var store = new TriggerScanner.Scores() {
            public Double get(String k) { return db.get(k); }
            public void put(String k, double p) { db.put(k, p); }
        };
        var source = new TriggerScanner.MediaSource() {
            public long duration(ScanPost.Media m) { return 119_750; }
            public TriggerScanner.Payload image(ScanPost.Media m) { throw new AssertionError(); }
            public Video video(ScanPost.Media m) { return new Video() {
                public long durationMs() { return 119_750; }
                public TriggerScanner.Payload section(Section s) throws IOException {
                    if (s.startMs() != 0) {
                        try { if (!first.await(2, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("first request not started"); }
                        catch (InterruptedException e) { throw new IOException(e); }
                        secondPrepared.countDown();
                        throw new IOException("second section failed");
                    }
                    return new TriggerScanner.Payload("video/mp4", new byte[]{1});
                }
                public void close() { closed.set(true); }
            }; }
        };
        var scanner = new TriggerScanner((text, media, questions) -> {
            if (media == null) return Map.of(STANDARD, .1);
            first.countDown();
            try { if (!release.await(3, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("test timeout"); }
            catch (InterruptedException e) { throw new IOException(e); }
            return Map.of(STANDARD, .2, START, .3);
        }, source, store, executor);
        var post = new ScanPost("vid", "safe", List.of(new ScanPost.Media("v", VIDEO, "x", 119_750)), List.of());
        try {
            var work = caller.submit(() -> scanner.scan(post, id -> null));
            assertTrue(secondPrepared.await(2, java.util.concurrent.TimeUnit.SECONDS));
            assertFalse("released media slot while first video request remained active", work.isDone());
            assertFalse("closed source before first video request completed", closed.get());
            release.countDown();
            assertThrows(java.util.concurrent.ExecutionException.class, work::get);
            assertTrue(closed.get());
        } finally { release.countDown(); caller.shutdownNow(); executor.shutdownNow(); }
    }

    @Test public void interruptedMediaJobJoinsStartedTextBeforeReturning() throws Exception {
        var pool = java.util.concurrent.Executors.newFixedThreadPool(1);
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var imageProcessed = new java.util.concurrent.CountDownLatch(1);
        var cache = new java.util.concurrent.ConcurrentHashMap<String, Double>();
        var store = new TriggerScanner.Scores() {
            public Double get(String k) { return cache.get(k); }
            public void put(String k, double p) { cache.put(k, p); }
        };
        var media = new TriggerScanner.MediaSource() {
            public TriggerScanner.Payload image(ScanPost.Media m) throws IOException {
                try { if (!entered.await(2, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("not entered"); }
                catch (InterruptedException e) { throw new IOException(e); }
                imageProcessed.countDown();
                throw new IOException("media failed");
            }
            public Video video(ScanPost.Media m) { throw new AssertionError(); }
        };
        var scanner = new TriggerScanner((text, payload, qs) -> {
            entered.countDown();
            try { if (!release.await(3, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("timeout"); }
            catch (InterruptedException e) { throw new IOException(e); }
            return Map.of(STANDARD, .1);
        }, media, store, pool);
        var post = new ScanPost("i", "safe", List.of(new ScanPost.Media("img", IMAGE, "x", 0)), List.of());
        var finished = new java.util.concurrent.CountDownLatch(1);
        var worker = new Thread(() -> { try { scanner.scan(post, id -> null); } catch (IOException expected) {} finally { finished.countDown(); } });
        try {
            worker.start();
            assertTrue(imageProcessed.await(2, java.util.concurrent.TimeUnit.SECONDS));
            worker.interrupt();
            assertFalse("returned while started request was active", finished.await(200, java.util.concurrent.TimeUnit.MILLISECONDS));
            release.countDown();
            assertTrue(finished.await(2, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue("interrupt flag not restored", worker.isInterrupted());
        } finally { release.countDown(); worker.join(3000); pool.shutdownNow(); }
    }

    @Test public void incompleteSectionStaysPendingAndCanRetry() throws Exception {
        var root = new ScanPost("m", "A blue square", List.of(new ScanPost.Media("v", VIDEO, "test", 119_750)), List.of());
        var s = scanner((t, m, q) -> Map.of(STANDARD, .02));
        assertThrows(IOException.class, () -> s.scan(root, id -> null));
        assertEquals(1, scores.size()); // text cached; neither question marked done for the incomplete pair
        assertEquals(1, closed);
        assertEquals(List.of(new Section(0, 60_000, true), new Section(60_000, 120_000, true)), forDuration(121_000));
        assertEquals(List.of(new Section(0, 60_000, true), new Section(60_000, 120_000, true)), forDuration(360_000));
        assertEquals(List.of(new Section(0, 59_000, false)), forDuration(59_000));
        assertEquals(List.of(new Section(0, 60_000, false), new Section(60_000, 61_000, false)), forDuration(61_000));
    }




    @Test public void openingThreadReusesOriginalAndQuoteAndScreensNewParent() throws Exception {
        var quote = new ScanPost("q", "Blue sky", List.of(new ScanPost.Media("image", IMAGE, "fixture", 0)), List.of());
        var original = new ScanPost("r", "A nice day", List.of(), List.of(new ScanPost.Link(QUOTE, "q")));
        var parent = new ScanPost("p", "An older reply", List.of(), List.of());
        var detailed = new ScanPost("r", "A nice day", List.of(), List.of(new ScanPost.Link(QUOTE, "q"), new ScanPost.Link(PARENT, "p")));
        var s = scanner((t, m, q) -> Map.of(STANDARD, .03));
        s.scan(original, id -> id.equals("q") ? quote : null);
        assertEquals(3, requests.size()); // original text, quote text and quote image
        assertEquals(1, images);
        s.scan(detailed, id -> id.equals("q") ? quote : id.equals("p") ? parent : null);
        assertEquals(4, requests.size()); // only newly loaded parent reaches provider
        assertEquals(2, images); // media re-read to verify its bytes
        s.scan(quote, id -> null);
        assertEquals(4, requests.size()); // quoted post in its own view is cached too
    }

    @Test public void gifWithUnknownDurationIsMeasuredOnceAndReusesVideoDecision() throws Exception {
        var cache = new java.util.concurrent.ConcurrentHashMap<String, Double>();
        var downloads = new java.util.concurrent.atomic.AtomicInteger();
        var decisions = new java.util.concurrent.atomic.AtomicInteger();
        var store = new TriggerScanner.Scores() {
            public Double get(String k) { return cache.get(k); }
            public void put(String k, double p) { cache.put(k, p); }
        };
        var media = new TriggerScanner.MediaSource() {
            public long duration(ScanPost.Media m) { return 1250; }
            public TriggerScanner.Payload image(ScanPost.Media m) { throw new AssertionError(); }
            public Video video(ScanPost.Media m) {
                downloads.incrementAndGet();
                return new Video() {
                    public long durationMs() { return 1250; }
                    public TriggerScanner.Payload section(VideoScanPlan.Section section) {
                        assertEquals(new Section(0, 1250, false), section);
                        return new TriggerScanner.Payload("video/mp4", new byte[]{1});
                    }
                    public void close() {}
                };
            }
        };
        var scanner = new TriggerScanner((context, data, questions) -> {
            decisions.incrementAndGet();
            return Map.of(STANDARD, data == null ? .02 : .21);
        }, media, store);
        var gif = new ScanPost("17", "Funny animation", List.of(new ScanPost.Media("gif", GIF, "fixture", 0)), List.of());
        assertEquals(.21, scanner.scan(gif, id -> null).maximum(), 0);
        assertEquals(.21, scanner.scan(gif, id -> null).maximum(), 0);
        assertEquals(2, downloads.get()); // re-extracted before trusting cached scores
        assertEquals(2, decisions.get());
    }

    @Test public void sameUrlChangedImageOrVideoBytesNeverReuseOldClearance() throws Exception {
        for (var kind : List.of(IMAGE, VIDEO)) {
            var cache = new java.util.concurrent.ConcurrentHashMap<String,Double>();
            int[] revision={1}, mediaCalls={0};
            var store=new TriggerScanner.Scores(){public Double get(String k){return cache.get(k);} public void put(String k,double v){cache.put(k,v);}};
            var source=new TriggerScanner.MediaSource(){
                public long duration(ScanPost.Media m){return 1000;}
                public TriggerScanner.Payload image(ScanPost.Media m){return new TriggerScanner.Payload("image/jpeg",new byte[]{(byte)revision[0]});}
                public Video video(ScanPost.Media m){return new Video(){
                    public long durationMs(){return 1000;}
                    public TriggerScanner.Payload section(Section section){return new TriggerScanner.Payload("video/mp4",new byte[]{(byte)revision[0]});}
                    public void close(){}
                };}
            };
            var scan=new TriggerScanner((t,p,q)->{
                if(p==null)return Map.of(STANDARD,.01);
                mediaCalls[0]++;return Map.of(STANDARD,p.bytes()[0]==1?.02:.9);
            },source,store);
            var post=new ScanPost("p","blue square",List.of(new ScanPost.Media("media",kind,"same-url",1000)),List.of());
            assertEquals(.02,scan.scan(post,id->null).maximum(),0);
            assertEquals(.02,scan.scan(post,id->null).maximum(),0);assertEquals(1,mediaCalls[0]);
            revision[0]=2;
            assertEquals(.9,scan.scan(post,id->null).maximum(),0);assertEquals(2,mediaCalls[0]);
        }
    }

    @Test public void emptyOrWrongTypeMediaCannotBeClearedByProvider() throws Exception {
        var store=new TriggerScanner.Scores(){public Double get(String k){return null;}public void put(String k,double p){}};
        for (TriggerScanner.Payload invalid : List.of(new TriggerScanner.Payload("image/jpeg",new byte[0]),new TriggerScanner.Payload("text/plain",new byte[]{1}))) {
            var source=new TriggerScanner.MediaSource(){public TriggerScanner.Payload image(ScanPost.Media m){return invalid;}public Video video(ScanPost.Media m){throw new AssertionError();}};
            var scan=new TriggerScanner((t,p,q)->{assertNull(p);return Map.of(STANDARD,.01);},source,store);
            var post=new ScanPost("p","blue",List.of(new ScanPost.Media("i",IMAGE,"url",0)),List.of());
            assertThrows(IOException.class,()->scan.scan(post,id->null));
        }
    }

    @Test public void concurrentIdenticalPostsShareTextAndMediaRequests() throws Exception {
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        var cache = new java.util.concurrent.ConcurrentHashMap<String, Double>();
        var firstStarted = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var textCalls = new java.util.concurrent.atomic.AtomicInteger();
        var imageCalls = new java.util.concurrent.atomic.AtomicInteger();
        var downloads = new java.util.concurrent.atomic.AtomicInteger();
        var store = new TriggerScanner.Scores() {
            public Double get(String key) { return cache.get(key); }
            public void put(String key, double p) { cache.put(key, p); }
        };
        var media = new TriggerScanner.MediaSource() {
            public TriggerScanner.Payload image(ScanPost.Media m) { downloads.incrementAndGet(); return new TriggerScanner.Payload("image/jpeg", new byte[]{1}); }
            public Video video(ScanPost.Media m) { throw new AssertionError(); }
        };
        var scanner = new TriggerScanner((text, payload, questions) -> {
            if (payload == null) {
                textCalls.incrementAndGet(); firstStarted.countDown();
                try { if (!release.await(3, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("test timeout"); }
                catch (InterruptedException e) { throw new IOException(e); }
            } else imageCalls.incrementAndGet();
            return Map.of(STANDARD, .03);
        }, media, store);
        var post = new ScanPost("same", "Blue square", List.of(new ScanPost.Media("i", IMAGE, "x", 0)), List.of());
        try {
            var a = pool.submit(() -> scanner.scan(post, id -> null));
            assertTrue(firstStarted.await(3, java.util.concurrent.TimeUnit.SECONDS));
            var b = pool.submit(() -> scanner.scan(post, id -> null));
            release.countDown();
            assertEquals(a.get(3, java.util.concurrent.TimeUnit.SECONDS), b.get(3, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1, textCalls.get()); assertEquals(1, imageCalls.get()); assertEquals(2, downloads.get());
        } finally { release.countDown(); pool.shutdownNow(); }
    }

    @Test public void textRequestOverlapsMediaPreparationWithoutSkippingEither() throws Exception {
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        var started = new java.util.concurrent.CountDownLatch(1);
        var mediaStarted = new java.util.concurrent.CountDownLatch(1);
        var cache = new java.util.concurrent.ConcurrentHashMap<String, Double>();
        var model = (TriggerScanner.Models) (text, payload, questions) -> {
            if (payload == null) {
                started.countDown();
                try { if (!mediaStarted.await(3, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("Media did not overlap"); }
                catch (InterruptedException e) { throw new IOException(e); }
            }
            return Map.of(STANDARD, payload == null ? .03 : .17);
        };
        var source = new TriggerScanner.MediaSource() {
            public TriggerScanner.Payload image(ScanPost.Media item) throws IOException {
                try { if (!started.await(3, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("Text did not overlap"); }
                catch (InterruptedException e) { throw new IOException(e); }
                mediaStarted.countDown();
                return new TriggerScanner.Payload("image/jpeg", new byte[]{1});
            }
            public Video video(ScanPost.Media item) { throw new AssertionError(); }
        };
        var store = new TriggerScanner.Scores() {
            public Double get(String key) { return cache.get(key); }
            public void put(String key, double p) { cache.put(key, p); }
        };
        try {
            var scanner = new TriggerScanner(model, source, store, executor);
            var post = new ScanPost("parallel", "A blue square", List.of(new ScanPost.Media("i", IMAGE, "x", 0)), List.of());
            assertEquals(.17, scanner.scan(post, id -> null).maximum(), 0);
            assertEquals(2, cache.size());
        } finally { executor.shutdownNow(); }
    }

    @Test public void lexiconMatchesStandaloneUnicodeObfuscationNotBenignSubstrings() {
        var lex = TriggerLexicon.bundled();
        assertTrue(lex.sizeForTest() >= 3000);
        assertEquals(List.of(), lex.brokenEntriesForTest());
        assertTrue(lex.hides("ＰＯＲＮＯＧＲＡＰＨＹ"));
        assertTrue(lex.hides("p\u200bornography"));
        assertFalse(lex.hides("This is a Scunthorpe sports report with peaches and eggplants."));
    }
}
