package app.morphe.extension.reddit.trigger;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import org.json.JSONObject;

/** Android Keystore AES/GCM encryption, independent of exportable settings registries. */
public final class TriggerSettings {
    public static final String ID = "reddit.content.porn_trigger_filter";
    private static final String ALIAS = "morphe.reddit.trigger.keys.v1";
    private static final String TRANSFORM = "AES/GCM/NoPadding";
    private static final int IV = 12;
    public static final double DEFAULT_THRESHOLD = 0.10;

    private TriggerSettings() {}
    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("reddit_trigger_filter_v1", Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context context) { return prefs(context).getBoolean("consented", false); }
    public static double threshold(Context context) {
        try {
            double p = Double.parseDouble(prefs(context).getString("threshold", "0.10"));
            if (Double.isFinite(p) && p >= 0 && p <= 1) return p;
        } catch (RuntimeException ignored) {}
        return DEFAULT_THRESHOLD;
    }
    public static void set(Context context, boolean enabled, double threshold) {
        if (!Double.isFinite(threshold) || threshold < 0 || threshold > 1) throw new IllegalArgumentException("threshold");
        prefs(context).edit().putBoolean("consented", enabled).putString("threshold", Double.toString(threshold)).apply();
    }

    public static synchronized DecisionClient.Keys readKeys(Context context) throws Exception {
        String value = prefs(context).getString("credentials", "");
        if (value.isEmpty()) return new DecisionClient.Keys("", "", "");
        byte[] packet = Base64.decode(value, Base64.NO_WRAP);
        if (packet.length <= IV) throw new IllegalStateException("Cannot read saved credentials");
        Cipher cipher = Cipher.getInstance(TRANSFORM);
        cipher.init(Cipher.DECRYPT_MODE, key(false), new GCMParameterSpec(128, packet, 0, IV));
        byte[] clear = cipher.doFinal(packet, IV, packet.length - IV);
        try {
            JSONObject json = new JSONObject(new String(clear, StandardCharsets.UTF_8));
            return new DecisionClient.Keys(json.getString("g"), json.getString("t"), json.getString("a"));
        } finally { Arrays.fill(clear, (byte) 0); }
    }

    public static synchronized void writeKeys(Context context, DecisionClient.Keys keys) throws Exception {
        if (keys.gemini().isEmpty() && keys.token().isEmpty() && keys.account().isEmpty()) {
            if (!prefs(context).edit().remove("credentials").commit()) throw new IllegalStateException("Save failed");
            return;
        }
        Cipher cipher = Cipher.getInstance(TRANSFORM);
        cipher.init(Cipher.ENCRYPT_MODE, key(true));
        byte[] plain = new JSONObject().put("g", keys.gemini()).put("t", keys.token()).put("a", keys.account())
                .toString().getBytes(StandardCharsets.UTF_8);
        try {
            byte[] iv = cipher.getIV();
            if (iv.length != IV) throw new IllegalStateException("Unexpected credential cipher format");
            byte[] encrypted = cipher.doFinal(plain);
            byte[] packet = Arrays.copyOf(iv, iv.length + encrypted.length);
            System.arraycopy(encrypted, 0, packet, iv.length, encrypted.length);
            if (!prefs(context).edit().putString("credentials", Base64.encodeToString(packet, Base64.NO_WRAP)).commit()) {
                throw new IllegalStateException("Save failed");
            }
        } finally { Arrays.fill(plain, (byte) 0); }
    }

    private static SecretKey key(boolean create) throws Exception {
        KeyStore keystore = KeyStore.getInstance("AndroidKeyStore");
        keystore.load(null);
        if (keystore.containsAlias(ALIAS)) return (SecretKey) keystore.getKey(ALIAS, null);
        if (!create) throw new IllegalStateException("Saved credential key is unavailable");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }
}
