package dev.anya.lootrecipe.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.math.BigDecimal;
import java.util.Set;

/** One manager-owned change to one original resource, guarded by its source hash. */
public record Rule(String domain, String source, String path, String action,
                   int weight, String baselineHash) {
    private static final Set<String> FIELDS =
            Set.of("domain", "source", "path", "action", "weight", "baselineHash");

    public String key() {
        return domain + "|" + source + "|" + path;
    }

    public JsonObject toJson() {
        RuleEngine.validateRule(this);
        JsonObject json = new JsonObject();
        json.addProperty("domain", domain);
        json.addProperty("source", source);
        json.addProperty("path", path);
        json.addProperty("action", action);
        json.addProperty("weight", weight);
        json.addProperty("baselineHash", baselineHash);
        return json;
    }

    public static Rule fromJson(JsonObject json) {
        if (json == null || !json.keySet().equals(FIELDS)) {
            throw new IllegalArgumentException("A rule must contain exactly " + FIELDS);
        }
        JsonElement value = json.get("weight");
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("Rule weight must be an integer");
        }
        final int weight;
        try {
            weight = new BigDecimal(value.getAsString()).intValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            throw new IllegalArgumentException("Rule weight must be an integer", e);
        }
        Rule rule = new Rule(string(json, "domain"), string(json, "source"),
                string(json, "path"), string(json, "action"), weight,
                string(json, "baselineHash"));
        RuleEngine.validateRule(rule);
        return rule;
    }

    private static String string(JsonObject json, String field) {
        JsonElement element = json.get(field);
        if (!(element instanceof JsonPrimitive primitive) || !primitive.isString()) {
            throw new IllegalArgumentException("Rule " + field + " must be a string");
        }
        return primitive.getAsString();
    }
}
