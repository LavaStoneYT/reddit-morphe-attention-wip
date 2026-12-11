import android.media.MediaMetadataRetriever;
import android.media.MediaDataSource;
import java.io.RandomAccessFile;
import app.morphe.extension.reddit.trigger.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Android-only synthetic MP4 and mock-provider fixture; no real Reddit data or external calls. */
public final class SyntheticVideoProbe {
    private static final String DIR="/data/local/tmp/reddit-video-probe/";
    private static long duration(String path) throws IOException {
        try(MediaMetadataRetriever r=new MediaMetadataRetriever(); RandomAccessFile file=new RandomAccessFile(path,"r")) {
            r.setDataSource(new MediaDataSource() {
                public int readAt(long position,byte[] buffer,int offset,int size)throws IOException {
                    synchronized(file) {file.seek(position);return file.read(buffer,offset,size);}
                }
                public long getSize()throws IOException{return file.length();}
                public void close(){}
            });
            return Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
        } catch(Exception ex) { throw new IOException("fixture duration unavailable",ex); }
    }
    public static void main(String[] args) throws Exception {
        final Map<String,Double> scores=new HashMap<>(); final int[] videoCalls={0},textCalls={0},startQuestions={0};
        var cache=new TriggerScanner.Scores(){public Double get(String k){return scores.get(k);}public void put(String k,double p){scores.put(k,p);}};
        var source=new TriggerScanner.MediaSource(){
            public long duration(ScanPost.Media m)throws IOException{return SyntheticVideoProbe.duration(DIR+m.url()+".mp4");}
            public TriggerScanner.Payload image(ScanPost.Media m){throw new AssertionError("long graph downloaded image");}
            public Video video(ScanPost.Media m){
                return new Video(){
                    public long durationMs() throws IOException{return SyntheticVideoProbe.duration(DIR+m.url()+".mp4");}
                    public TriggerScanner.Payload section(VideoScanPlan.Section part)throws IOException{
                        String filename=part.startMs()==0?"part1.mp4":"part2.mp4";
                        long n=SyntheticVideoProbe.duration(DIR+filename);
                        if(n<=0 || n>60_000)throw new IOException("invalid fixture section duration");
                        return new TriggerScanner.Payload("video/mp4",Files.readAllBytes(Path.of(DIR+filename)));
                    }
                    public void close(){}
                };
            }
        };
        var scanner=new TriggerScanner((text,payload,questions)->{
            if(payload==null){textCalls[0]++;return Map.of(VideoScanPlan.STANDARD,.02);}
            videoCalls[0]++;
            if(payload.bytes().length<16)throw new IOException("bad synthetic MP4");
            if(questions.contains(VideoScanPlan.START)){startQuestions[0]++;return Map.of(VideoScanPlan.STANDARD,.03,VideoScanPlan.START,.04);}
            return Map.of(VideoScanPlan.STANDARD,.03);
        },source,cache);
        long shortMs=duration(DIR+"short.mp4"), longMs=duration(DIR+"long.mp4");
        if(shortMs>=120_000 || Math.round(shortMs/1000.0)!=120 || longMs<120_000)throw new AssertionError("unexpected fixture length "+shortMs+"/"+longMs);
        var shortPost=new ScanPost("short","blue synthetic video",List.of(new ScanPost.Media("s",ScanPost.Kind.VIDEO,"short",shortMs)),List.of());
        var v=scanner.scan(shortPost,id->null);
        if(v.maximum()!=.04 || videoCalls[0]!=2 || startQuestions[0]!=2 || textCalls[0]!=1)throw new AssertionError("short section decisions");
        scanner.scan(shortPost,id->null);
        if(videoCalls[0]!=2 || textCalls[0]!=1)throw new AssertionError("cached probabilities not reused");
        var longPost=new ScanPost("long","blue synthetic video",List.of(new ScanPost.Media("l",ScanPost.Kind.VIDEO,"long",longMs),new ScanPost.Media("i",ScanPost.Kind.IMAGE,"unused",0)),List.of());
        scanner.scan(longPost,id->null);
        if(videoCalls[0]!=2 || textCalls[0]!=2)throw new AssertionError("long video sent media");
        var linked=new ScanPost("linked","blue synthetic video",List.of(new ScanPost.Media("ll",ScanPost.Kind.LINKED_VIDEO,"long",longMs)),List.of());
        try {scanner.scan(linked,id->null);throw new AssertionError("long link cleared");}
        catch(MediaFailure expected) {if(expected.reason!=MediaFailure.Reason.LINKED_VIDEO_LONG)throw expected;}
        System.out.println("PASS Android synthetic MP4 and mock model: measured="+shortMs+"/"+longMs+" ms; two sections and start questions; cached scores; long native text-only; long linked blocked");
    }
}
