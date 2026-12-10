package app.morphe.extension.reddit.limits;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

/** Strict persistence codec. Corruption is an error, not an empty quota window. */
public final class QuotaStateCodec {
    private QuotaStateCodec() {}
    public static String encode(DailyPostQuota.State state) {
        try {
            JSONObject json = new JSONObject().put("schema", 1).put("window", state.windowStartMillis())
                .put("home", array(state.home())).put("search", array(state.search()))
                .put("homeText", array(state.homeText())).put("homeMedia", array(state.homeMedia()))
                .put("searchText", array(state.searchText())).put("searchMedia", array(state.searchMedia()));
            if (state.animatedHomeDay() != null) json.put("animatedHomeDay", state.animatedHomeDay().toString());
            return json.toString();
        } catch (JSONException e) { throw new IllegalStateException("Could not encode quota state", e); }
    }
    private static JSONArray array(Set<String> ids) {
        JSONArray array = new JSONArray();
        for (String id : new TreeSet<>(ids)) array.put(id);
        return array;
    }
    private static Set<String> ids(JSONObject json, String field) throws JSONException {
        JSONArray array = json.getJSONArray(field);
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < array.length(); i++) {
            Object value = array.get(i);
            if (!(value instanceof String id) || id.isEmpty() || !ids.add(id))
                throw new JSONException("Invalid or duplicate ID in " + field);
        }
        return ids;
    }
    public static DailyPostQuota.State decode(String serialized) {
        try {
            JSONObject json = new JSONObject(serialized);
            Object schema = json.get("schema"), start = json.get("window");
            if (!(schema instanceof Number) || ((Number) schema).doubleValue() != 1.0 ||
                !(start instanceof Number) || ((Number) start).longValue() < 0 ||
                ((Number) start).doubleValue() != ((Number) start).longValue())
                throw new JSONException("Invalid quota schema or window");
            Set<String> home = ids(json, "home"), search = ids(json, "search");
            Set<String> ht = ids(json, "homeText"), hm = ids(json, "homeMedia");
            Set<String> st = ids(json, "searchText"), sm = ids(json, "searchMedia");
            if (!home.containsAll(ht) || !home.containsAll(hm) || !search.containsAll(st) ||
                    !search.containsAll(sm) || !java.util.Collections.disjoint(ht, hm) ||
                    !java.util.Collections.disjoint(st, sm)) throw new JSONException("Invalid category membership");
            LocalDate date = json.has("animatedHomeDay") ? LocalDate.parse(json.getString("animatedHomeDay")) : null;
            return new DailyPostQuota.State(((Number) start).longValue(), home, search, date, ht, hm, st, sm);
        } catch (Exception e) { throw new IllegalStateException("Invalid stored quota state", e); }
    }
}
