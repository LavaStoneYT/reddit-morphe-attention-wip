package app.piko.quotaprobe;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import app.morphe.extension.reddit.trigger.DecisionClient;
import app.morphe.extension.reddit.trigger.TriggerSettings;

/** Android Keystore and preferences probe; uses synthetic, non-secret fixture strings. */
final class SettingsProbeChecks {
 static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
 static void run(Context c) throws Exception {
  var prefs=c.getSharedPreferences("reddit_trigger_filter_v1",Context.MODE_PRIVATE);
  prefs.edit().clear().commit();
  check(!TriggerSettings.enabled(c),"filter enabled without consent");
  var fake=new DecisionClient.Keys("synthetic-g-key","synthetic-c-token","00000000000000000000000000000000");
  TriggerSettings.writeKeys(c,fake);
  String encrypted=prefs.getString("credentials","");
  check(!encrypted.contains("synthetic-g-key") && !encrypted.contains("synthetic-c-token"),"plaintext persisted");
  check(TriggerSettings.readKeys(c).equals(fake),"keys did not decrypt");
  TriggerSettings.set(c,true,0.25);check(TriggerSettings.enabled(c) && TriggerSettings.threshold(c)==0.25,"settings mismatch");
  boolean bad=false;try{TriggerSettings.set(c,true,Double.NaN);}catch(IllegalArgumentException e){bad=true;}check(bad,"NaN allowed");
  prefs.edit().putString("credentials","not valid ciphertext").commit();
  bad=false;try{TriggerSettings.readKeys(c);}catch(Exception e){bad=true;}check(bad,"corrupt key accepted");
  TriggerSettings.writeKeys(c,new DecisionClient.Keys("","",""));check(TriggerSettings.readKeys(c).equals(new DecisionClient.Keys("","","")),"clear failed");
  prefs.edit().clear().commit();
 }
}
