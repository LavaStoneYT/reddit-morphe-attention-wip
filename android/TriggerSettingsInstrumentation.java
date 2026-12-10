package app.piko.quotaprobe;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;

/** Standalone Keystore/settings fixture, not Reddit or an integrated patch. */
public final class TriggerSettingsInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle bundle) { super.onCreate(bundle); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            SettingsProbeChecks.run(getTargetContext());
            result.putString("stream", "\nPASS Android Keystore synthetic credential fixture and settings\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("stream", "\nFAIL Android settings fixture: " + error.getClass().getSimpleName() + "\n");
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
