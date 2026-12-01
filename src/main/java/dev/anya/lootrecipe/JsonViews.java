package dev.anya.lootrecipe;

import com.google.gson.*;

public final class JsonViews {
    private JsonViews() {}
    public static String str(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }
    public static int integer(JsonObject o, String key, int fallback) {
        if (!o.has(key)) return fallback;
        try { return o.get(key).getAsBigDecimal().intValueExact(); }
        catch (RuntimeException e) { throw new IllegalArgumentException("Expected a whole number for " + key); }
    }
    public static JsonObject request(String action, String... pairs) {
        JsonObject o = new JsonObject(); o.addProperty("action", action);
        for (int i = 0; i < pairs.length; i += 2) o.addProperty(pairs[i], pairs[i + 1]);
        return o;
    }
    public static JsonObject view(String title, String mode, long version) {
        JsonObject v = new JsonObject(); v.addProperty("title", title); v.addProperty("mode", mode); v.addProperty("version", version);
        v.add("lines", new JsonArray()); v.add("rows", new JsonArray()); v.add("actions", new JsonArray()); return v;
    }
    public static void line(JsonObject v, String line) { v.getAsJsonArray("lines").add(line); }
    public static void row(JsonObject v, String title, String subtitle, JsonObject request) {
        JsonObject r = new JsonObject(); r.addProperty("title", title); r.addProperty("subtitle", subtitle);
        if (request != null) r.add("request", request); v.getAsJsonArray("rows").add(r);
    }
    public static void action(JsonObject v, String label, JsonObject request, boolean enabled) {
        JsonObject a = new JsonObject(); a.addProperty("label", label); a.add("request", request); a.addProperty("enabled", enabled); v.getAsJsonArray("actions").add(a);
    }
}
