package app.morphe.extension.reddit.trigger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class DecisionClientTest {
    private static final String ACCOUNT = "0123456789abcdef0123456789abcdef";
    private static final String BODY = "{\"answers\":{\"porn\":{\"noul\":0.02}}}";
    @Test public void textFallsBackToCloudflareWithoutLeakingKeysToStrings() throws Exception {
        var calls = new ArrayList<String>();
        var keys = new DecisionClient.Keys("fake-google", "fake-cf", ACCOUNT);
        var client = new DecisionClient(keys, (url, header, credential, body) -> {
            calls.add(url);
            if (calls.size() == 1) throw new IOException("simulated");
            return new JSONObject().put("success", true).put("result", new JSONObject(BODY));
        });
        assertEquals(.02, client.decide("mild test", null, List.of("porn")).get("porn"), 0);
        assertEquals(2, calls.size()); assertTrue(calls.get(1).endsWith("/clef"));
        assertFalse(keys.toString().contains("fake-google")); assertFalse(keys.toString().contains("fake-cf"));
    }
    @Test public void videoRequiresOmniAndDoesNotFallBackToGemini() throws Exception {
        var calls = new ArrayList<String>();
        var payload = new TriggerScanner.Payload("video/mp4", new byte[]{1});
        var keys = new DecisionClient.Keys("fake-google", "fake-cf", ACCOUNT);
        var client = new DecisionClient(keys, (url, header, credential, body) -> {
            calls.add(url); throw new IOException("simulated failure");
        });
        assertThrows(DecisionClient.Failure.class, () -> client.decide("test", payload, List.of("porn")));
        assertEquals(1, calls.size()); assertTrue(calls.get(0).endsWith("/clef-omni"));
        var onlyGemini = new DecisionClient(new DecisionClient.Keys("fake-google", "", ""),
                (url, header, credential, body) -> { throw new AssertionError("video sent to Gemini"); });
        var failure = assertThrows(DecisionClient.Failure.class,
                () -> onlyGemini.decide("test", payload, List.of("porn")));
        assertEquals(DecisionClient.Problem.NO_VIDEO_PROVIDER, failure.problem);
    }
    @Test public void unavailableProvidersDoNotProduceClearance() {
        var client = new DecisionClient(new DecisionClient.Keys("", "", ""));
        var failure = assertThrows(DecisionClient.Failure.class, () -> client.decide("test", null, List.of("porn")));
        assertEquals(DecisionClient.Problem.NO_PROVIDER, failure.problem);
    }
}
