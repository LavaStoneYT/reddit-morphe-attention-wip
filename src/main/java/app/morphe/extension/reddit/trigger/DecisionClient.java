package app.morphe.extension.reddit.trigger;

import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.HttpsURLConnection;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Only fixed HTTPS provider destinations. No body, key or URL is reported to logs. */
public final class DecisionClient implements TriggerScanner.Models {
    private static final String GOOGLE = "https://generativelanguage.googleapis.com/v1beta/decisions";
    private static final String WORKERS = "https://api.cloudflare.com/client/v4/accounts/";
    static final int TIMEOUT_MS = 8_000;
    static final int VIDEO_TIMEOUT_MS = 45_000;
    public static final String STANDARD = "Could this be a porn trigger (explicit, nude or sexually suggestive)?";
    public static final String START = "Does this look like the start of a porn video?";
    private static final int MAX_RESPONSE_BYTES = 128 * 1024;
    private static final ScheduledThreadPoolExecutor DEADLINES = new ScheduledThreadPoolExecutor(4, task -> {
        Thread thread = new Thread(task, "Reddit-decision-deadlines");
        thread.setDaemon(true);
        return thread;
    });
    static { DEADLINES.setRemoveOnCancelPolicy(true); }

    public record Keys(String gemini, String token, String account) {
        public boolean hasGemini() { return !gemini.isEmpty(); }
        public boolean hasCloudflare() { return !token.isEmpty() && account.matches("[a-fA-F0-9]{32}"); }
        public boolean hasPartialCloudflare() { return (!token.isEmpty() || !account.isEmpty()) && !hasCloudflare(); }
        public boolean hasProvider() { return hasGemini() || hasCloudflare(); }
        @Override public String toString() { return "[provider credentials]"; }
    }
    public interface Requester {
        JSONObject request(String endpoint, String header, String credential, JSONObject body) throws IOException;
    }
    private final Keys keys;
    private final Requester requester;

    public DecisionClient(Keys keys) { this(keys, DecisionClient::httpsPost); }
    public DecisionClient(Keys keys, Requester requester) { this.keys = keys; this.requester = requester; }

    /** Coarse, non-sensitive outcomes only: do not expose request URLs, headers or bodies. */
    public enum Problem {
        NO_PROVIDER, NO_VIDEO_PROVIDER, CREDENTIALS_UNAVAILABLE, REJECTED, RATE_LIMIT, NETWORK, RESPONSE;

        public String explanation() {
            return switch (this) {
                case NO_PROVIDER -> "Add a provider in Porn-trigger filter settings.";
                case NO_VIDEO_PROVIDER -> "Video and GIF screening needs Gemini or a Cloudflare Workers AI token and account ID.";
                case CREDENTIALS_UNAVAILABLE -> "Saved credentials couldn’t be read. Clear them and enter them again.";
                case REJECTED -> "Check the saved credentials and model permissions.";
                case RATE_LIMIT -> "The provider is limiting requests. Try again later.";
                case NETWORK -> "Couldn’t reach the decision provider. Check your connection and try again.";
                case RESPONSE -> "The provider didn’t return a usable decision.";
            };
        }
    }

    public static final class Failure extends IOException {
        public final Problem problem;
        public Failure(Problem problem) { super(problem.name()); this.problem = problem; }
    }

    private static final String TEST_TEXT = "Connection test: a blue square on a white background.";

    /** Only called by the explicit settings action. Always sends the fixed test sentence. */
    public void testConnection(boolean cloudflare) throws Failure {
        if (cloudflare) {
            if (!keys.hasCloudflare()) throw new Failure(Problem.NO_PROVIDER);
            cloudflare(TEST_TEXT, null, List.of(VideoScanPlan.STANDARD));
        } else {
            if (!keys.hasGemini()) throw new Failure(Problem.NO_PROVIDER);
            gemini(TEST_TEXT, null, List.of(VideoScanPlan.STANDARD));
        }
    }

    @Override public void requireVideoProvider() throws Failure {
        if (!keys.hasCloudflare() && !keys.hasGemini()) throw new Failure(Problem.NO_VIDEO_PROVIDER);
    }

    @Override public Map<String, Double> decide(String context, TriggerScanner.Payload payload,
                                                List<String> questionIds) throws Failure {
        boolean video = payload != null && payload.mimeType().startsWith("video/");
        if (video) {
            requireVideoProvider();
            // Preserve the previously selected video provider when it is configured. Gemini can
            // now handle inline video as well, and serves as a fallback when Cloudflare fails.
            if (keys.hasCloudflare()) {
                try { return cloudflare(context, payload, questionIds); }
                catch (Failure error) { if (!keys.hasGemini()) throw error; }
            }
            return gemini(context, payload, questionIds);
        }
        if (keys.hasGemini()) {
            try { return gemini(context, payload, questionIds); }
            catch (Failure error) { if (!keys.hasCloudflare()) throw error; }
        }
        if (!keys.hasCloudflare()) throw new Failure(Problem.NO_PROVIDER);
        return cloudflare(context, payload, questionIds);
    }

    private Map<String, Double> gemini(String text, TriggerScanner.Payload payload, List<String> ids) throws Failure {
        try {
            return DecisionProbability.answers(requester.request(GOOGLE, "x-goog-api-key", keys.gemini(),
                    googleBody(text, payload, ids)), false, ids);
        } catch (Failure failure) {
            throw failure;
        } catch (IOException | JSONException error) {
            throw new Failure(Problem.RESPONSE);
        }
    }

    private Map<String, Double> cloudflare(String text, TriggerScanner.Payload payload, List<String> ids) throws Failure {
        String model = payload != null && payload.mimeType().startsWith("video/") ? "clef-omni" : "clef";
        try {
            return DecisionProbability.answers(requester.request(WORKERS + keys.account()
                    + "/ai/run/@cf/cloudflare/" + model, "Authorization", "Bearer " + keys.token(),
                    cloudflareBody(model, text, payload, ids)), true, ids);
        } catch (Failure failure) {
            throw failure;
        } catch (IOException | JSONException error) {
            throw new Failure(Problem.RESPONSE);
        }
    }

    private static JSONObject questions(List<String> ids) throws JSONException {
        JSONObject out = new JSONObject();
        for (String id : ids) {
            String text = switch (id) {
                case VideoScanPlan.STANDARD -> STANDARD;
                case VideoScanPlan.START -> START;
                default -> throw new JSONException("Invalid decision question");
            };
            out.put(id, new JSONObject().put("type", "noul").put("instructions", text));
        }
        return out;
    }

    static JSONObject googleBody(String context, TriggerScanner.Payload image, List<String> ids) throws JSONException {
        Object input = context;
        if (image != null) {
            String type = image.mimeType().startsWith("video/") ? "video" : "image";
            input = new JSONArray().put(new JSONObject().put("type", "text").put("text", context))
                    .put(new JSONObject().put("type", type).put("mime_type", image.mimeType())
                            .put("data", Base64.encodeToString(image.bytes(), Base64.NO_WRAP)));
        }
        return new JSONObject().put("model", "gemini-decision-1").put("input", input).put("questions", questions(ids));
    }

    static JSONObject cloudflareBody(String model, String context, TriggerScanner.Payload media,
                                     List<String> ids) throws JSONException {
        JSONObject out = new JSONObject().put("model", model).put("state", context).put("questions", questions(ids));
        if (media != null) out.put(media.mimeType().startsWith("video/") ? "videos" : "images",
                new JSONArray().put("data:" + media.mimeType() + ";base64,"
                        + Base64.encodeToString(media.bytes(), Base64.NO_WRAP)));
        return out;
    }

    static ScheduledFuture<?> deadline(HttpsURLConnection c) { return deadline(c, TIMEOUT_MS); }
    static ScheduledFuture<?> deadline(HttpsURLConnection c, int timeout) {
        return DEADLINES.schedule(c::disconnect, timeout, TimeUnit.MILLISECONDS);
    }

    private static boolean videoRequest(JSONObject body) {
        if (body.has("videos")) return true;
        JSONArray input = body.optJSONArray("input");
        if (input == null) return false;
        for (int i = 0; i < input.length(); i++) {
            JSONObject block = input.optJSONObject(i);
            if (block != null && "video".equals(block.optString("type"))) return true;
        }
        return false;
    }

    public static JSONObject httpsPost(String endpoint, String header, String credential, JSONObject body)
            throws IOException {
        HttpsURLConnection c = null;
        ScheduledFuture<?> deadline = null;
        try {
            c = (HttpsURLConnection) new URL(endpoint).openConnection();
            int timeout = videoRequest(body) ? VIDEO_TIMEOUT_MS : TIMEOUT_MS;
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(timeout);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestMethod("POST");
            c.setRequestProperty(header, credential);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setDoOutput(true);
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(data.length);
            deadline = deadline(c, timeout);
            try (var output = c.getOutputStream()) { output.write(data); }
            int status = c.getResponseCode();
            if (status != 200) throw new Failure(switch (status) {
                case 401, 403 -> Problem.REJECTED;
                // Google API_KEY_INVALID can be 400. The request may also be invalid; don't
                // claim the key is definitely bad without inspecting the provider's response.
                case 400, 404 -> Problem.RESPONSE;
                case 429 -> Problem.RATE_LIMIT;
                default -> status >= 500 ? Problem.NETWORK : Problem.RESPONSE;
            });
            try (var input = c.getInputStream(); var out = new ByteArrayOutputStream()) {
                byte[] block = new byte[4096];
                for (int n; (n = input.read(block)) != -1;) {
                    if (out.size() + n > MAX_RESPONSE_BYTES) throw new Failure(Problem.RESPONSE);
                    out.write(block, 0, n);
                }
                try {
                    return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
                } catch (JSONException error) {
                    throw new Failure(Problem.RESPONSE);
                }
            }
        } catch (Failure error) {
            throw error;
        } catch (RuntimeException error) {
            throw new Failure(Problem.RESPONSE);
        } catch (IOException error) {
            throw new Failure(Problem.NETWORK);
        } finally {
            if (deadline != null) deadline.cancel(false);
            if (c != null) c.disconnect();
        }
    }
}
