package app.morphe.extension.reddit.trigger;

import static org.junit.Assert.*;

import java.io.IOException;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;

public class DecisionProbabilityTest {
    @Test public void neverTreatConfidenceInNoAsProbabilityOfYes() throws Exception {
        var response = new JSONObject("{\"answers\":{\"porn\":{\"label\":\"no\",\"confidence\":0.99,\"noul\":0.01}}}");
        assertEquals(.01, DecisionProbability.answers(response, false, List.of("porn")).get("porn"), 0);
        var cf = new JSONObject().put("success", true).put("result", response);
        assertEquals(.01, DecisionProbability.answers(cf, true, List.of("porn")).get("porn"), 0);
        response.getJSONObject("answers").getJSONObject("porn").remove("noul");
        assertThrows(IOException.class, () -> DecisionProbability.answers(response, false, List.of("porn")));
    }

    @Test public void nonFiniteMissingOrOutOfRangeCannotBecomeAnAllow() throws Exception {
        var missing = new JSONObject("{\"answers\":{\"porn\":{\"noul\":0.1}}}");
        assertThrows(IOException.class, () -> DecisionProbability.answers(missing, false, List.of("porn", "start")));
        for (String p : List.of("-1", "1.1", "\"NaN\"")) {
            var invalid = new JSONObject("{\"answers\":{\"porn\":{\"noul\":" + p + "}}}");
            assertThrows(IOException.class, () -> DecisionProbability.answers(invalid, false, List.of("porn")));
        }
        var logs = new JSONObject("{\"logprobs\":[{\"token\":\" yes\",\"logprob\":-2.302585093},"
                + "{\"token\":\" no\",\"logprob\":-0.105360516}]}");
        assertEquals(.1, DecisionProbability.probability(logs), 1e-8);
    }
}
