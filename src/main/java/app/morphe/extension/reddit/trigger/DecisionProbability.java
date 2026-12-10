package app.morphe.extension.reddit.trigger;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Adapter for decision probabilities. Confidence is explicitly not P(yes). */
public final class DecisionProbability {
    private DecisionProbability() {}

    public static Map<String, Double> answers(JSONObject response, boolean cloudflare,
                                               List<String> questions) throws IOException {
        try {
            if (cloudflare && !response.optBoolean("success", false)) throw new JSONException("API error");
            JSONObject root = cloudflare ? response.getJSONObject("result") : response;
            JSONObject answers = root.getJSONObject("answers");
            Map<String, Double> result = new LinkedHashMap<>();
            for (String question : questions) result.put(question, probability(answers.getJSONObject(question)));
            return result;
        } catch (JSONException | IllegalArgumentException e) {
            // No response bodies in logs or exception messages.
            throw new IOException("Incomplete or invalid decision response");
        }
    }

    static double probability(JSONObject answer) throws JSONException {
        if (answer.has("noul")) return validated(answer.getDouble("noul"));
        JSONArray tokens = answer.optJSONArray("logprobs");
        if (tokens != null) {
            Double yes = null, no = null;
            for (int i = 0; i < tokens.length(); i++) {
                JSONObject token = tokens.getJSONObject(i);
                double log = token.getDouble("logprob");
                if (!Double.isFinite(log) || log > 0) throw new JSONException("Invalid logprob");
                switch (token.getString("token").trim().toLowerCase(Locale.ROOT)) {
                    case "yes" -> yes = yes == null ? log : Math.max(yes, log);
                    case "no" -> no = no == null ? log : Math.max(no, log);
                }
            }
            if (yes != null && no != null) {
                double max = Math.max(yes, no);
                double p = Math.exp(yes - max), n = Math.exp(no - max);
                return validated(p / (p + n));
            }
        }
        return validated(answer.getDouble("p_yes"));
    }

    private static double validated(double probability) throws JSONException {
        if (!Double.isFinite(probability) || probability < 0 || probability > 1) {
            throw new JSONException("Invalid probability");
        }
        return probability;
    }
}
