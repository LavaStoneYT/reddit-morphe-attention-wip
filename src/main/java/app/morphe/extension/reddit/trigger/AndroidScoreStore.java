package app.morphe.extension.reddit.trigger;

import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Bounded, atomic persisted raw component probabilities. Keys are SHA-256 digests
 * (not post text, URLs or credentials). Values are NOT encrypted and are private
 * app preferences; callers must separately disclose data handling. Corrupt records
 * throw instead of silently returning a clearing decision. Not wired into Reddit.
 */
public final class AndroidScoreStore implements TriggerScanner.Scores {
    private static final String KEY="screening_scores_v1";
    private static final int MAX_ENTRIES=1024, MAX_KEY_LENGTH=32768;
    // Multiple instances in the same app process must not clobber each other's updates.
    private static final Object LOCK=new Object();
    private final SharedPreferences preferences;
    private final int capacity;
    public AndroidScoreStore(SharedPreferences preferences) { this(preferences,MAX_ENTRIES); }
    AndroidScoreStore(SharedPreferences preferences,int capacity) {
        this.preferences=java.util.Objects.requireNonNull(preferences);
        if(capacity<1 || capacity>MAX_ENTRIES)throw new IllegalArgumentException("capacity");
        this.capacity=capacity;
    }
    @Override public Double get(String key) {
        String digest=hashKey(key);
        synchronized (LOCK) {return read().get(digest);}
    }
    @Override public void put(String key,double probability) {
        String digest=hashKey(key);
        if (!Double.isFinite(probability) || probability<0 || probability>1) throw new IllegalArgumentException("probability");
        synchronized (LOCK) {
            LinkedHashMap<String,Double> values=read();
            values.remove(digest);values.put(digest,probability);
            while(values.size()>capacity) values.remove(values.keySet().iterator().next());
            JSONArray entries=new JSONArray();
            for (Map.Entry<String,Double> entry:values.entrySet()) entries.put(new JSONArray().put(entry.getKey()).put(entry.getValue()));
            try {
                String encoded=new JSONObject().put("version",1).put("entries",entries).toString();
                if(!preferences.edit().putString(KEY,encoded).commit()) throw new IllegalStateException("score save failed");
            } catch (JSONException ex) {throw new IllegalStateException("score encoding failed",ex);}
        }
    }
    private LinkedHashMap<String,Double> read() {
        LinkedHashMap<String,Double> out=new LinkedHashMap<>();
        try {
            if (!preferences.contains(KEY)) return out;
            String serialized=preferences.getString(KEY,null);
            if(serialized==null || serialized.length()>512_000) throw new IllegalStateException("invalid score store");
            JSONObject object=new JSONObject(serialized);
            if(object.getInt("version")!=1) throw new IllegalStateException("unsupported score store version");
            JSONArray entries=object.getJSONArray("entries");
            if(entries.length()>MAX_ENTRIES)throw new IllegalStateException("oversize score store");
            for(int i=0;i<entries.length();i++) {
                JSONArray row=entries.getJSONArray(i);
                if(row.length()!=2)throw new IllegalStateException("invalid score row");
                String digest=row.getString(0);double p=row.getDouble(1);
                if(!digest.matches("[0-9a-f]{64}") || !Double.isFinite(p) || p<0 || p>1 || out.putIfAbsent(digest,p)!=null)
                    throw new IllegalStateException("invalid score row");
            }
            return out;
        } catch (JSONException | ClassCastException ex) {throw new IllegalStateException("corrupt score store",ex);}
    }
    private static String hashKey(String key) {
        if(key==null || key.isEmpty() || key.length()>MAX_KEY_LENGTH)throw new IllegalArgumentException("score key");
        try {
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            char[] hex="0123456789abcdef".toCharArray(),out=new char[digest.length*2];
            for(int i=0;i<digest.length;i++){out[2*i]=hex[(digest[i]&255)>>>4];out[2*i+1]=hex[digest[i]&15];}
            return new String(out);
        } catch(NoSuchAlgorithmException ex) {throw new AssertionError(ex);}
    }
}
