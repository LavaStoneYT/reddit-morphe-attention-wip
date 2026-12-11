import android.content.SharedPreferences;
import app.morphe.extension.reddit.trigger.AndroidScoreStore;
import java.io.File;
import java.lang.reflect.Constructor;

/** Isolated synthetic SharedPreferences process-restart probe; not Reddit. */
public final class ScoreStoreProcessProbe {
    public static void main(String[] args) throws Exception {
        File file=new File("/data/local/tmp/reddit-synthetic-scores.xml");
        Class<?> type=Class.forName("android.app.SharedPreferencesImpl");
        Constructor<?> constructor=type.getDeclaredConstructor(File.class,int.class);constructor.setAccessible(true);
        SharedPreferences prefs=(SharedPreferences)constructor.newInstance(file,0);
        if(args.length!=1)throw new IllegalArgumentException();
        if(args[0].equals("write")) {
            if(!prefs.edit().clear().commit())throw new AssertionError("clear failed");
            var store=new AndroidScoreStore(prefs);
            store.put("synthetic-post/text/porn",.03);store.put("synthetic-post/video/section-1/start",.41);
            System.out.println("PASS: synthetic scores written");
        } else if(args[0].equals("read")) {
            var store=new AndroidScoreStore(prefs);
            if(!Double.valueOf(.03).equals(store.get("synthetic-post/text/porn")))throw new AssertionError("text score missing");
            if(!Double.valueOf(.41).equals(store.get("synthetic-post/video/section-1/start")))throw new AssertionError("section score missing");
            if(!prefs.edit().clear().commit())throw new AssertionError("cleanup failed");
            System.out.println("PASS: separate Android process restored independent raw synthetic scores");
        } else throw new IllegalArgumentException();
    }
}
