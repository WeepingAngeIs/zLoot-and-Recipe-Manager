package dev.anya.lootrecipe.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure resource transformation. No mutation is made until every target passes validation. */
public final class RuleEngine {
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final Set<String> DOMAINS = Set.of("recipe", "loot_table");
    private static final Set<String> EDITABLE_TYPES = Set.of(
            "minecraft:item", "minecraft:tag", "minecraft:loot_table", "minecraft:empty");
    private static final Pattern RESOURCE_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");
    private static final Pattern DIRECT_PATH =
            Pattern.compile("pools/(0|[1-9][0-9]*)/entries/(0|[1-9][0-9]*)");
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");
    public static final int MAX_RULES = 2_000;
    public static final int MAX_WEIGHT = 1_000_000;

    private RuleEngine() {}

    public static void validateRule(Rule rule) {
        if (rule == null) throw new IllegalArgumentException("Rule cannot be null");
        requireDomain(rule.domain());
        if (rule.source() == null || rule.source().length() > 512
                || !RESOURCE_ID.matcher(rule.source()).matches()) {
            throw new IllegalArgumentException("Rule source must be a namespaced resource ID");
        }
        if (rule.baselineHash() == null || !HASH.matcher(rule.baselineHash()).matches()) {
            throw new IllegalArgumentException("Rule must contain a lowercase SHA-256 baseline hash");
        }
        if (!"disable".equals(rule.action()) && !"weight".equals(rule.action())) {
            throw new IllegalArgumentException("Unsupported rule action: " + rule.action());
        }
        if ("recipe".equals(rule.domain())) {
            if (!"".equals(rule.path()) || !"disable".equals(rule.action())) {
                throw new IllegalArgumentException("Recipes only support disable with an empty path");
            }
        } else {
            parsePath(rule.path());
        }
        if ("weight".equals(rule.action())) {
            if (rule.weight() < 0 || rule.weight() > MAX_WEIGHT) {
                throw new IllegalArgumentException("Relative weight must be 0 through " + MAX_WEIGHT);
            }
        } else if (rule.weight() != 0) {
            throw new IllegalArgumentException("A disable rule must have weight zero");
        }
    }

    /** Validates list structure and duplicates, including rules for other resource domains. */
    static List<Rule> checkedRules(List<Rule> rules) {
        if (rules == null || rules.size() > MAX_RULES) {
            throw new IllegalArgumentException("Rule list is missing or exceeds " + MAX_RULES + " entries");
        }
        List<Rule> copy = new ArrayList<>(rules.size());
        Set<String> keys = new HashSet<>();
        for (Rule rule : rules) {
            validateRule(rule);
            if (!keys.add(rule.key())) {
                throw new IllegalArgumentException("Duplicate rule target: " + rule.key());
            }
            copy.add(rule);
        }
        return List.copyOf(copy);
    }

    public static Map<String, JsonElement> apply(String domain,
                                                Map<String, JsonElement> originals,
                                                List<Rule> rules) {
        requireDomain(domain);
        if (originals == null) throw new IllegalArgumentException("Original resource map is missing");
        List<Rule> checked = checkedRules(rules);

        // This first pass intentionally performs no edits, including no edits to callers' JSON.
        for (Rule rule : checked) {
            if (!domain.equals(rule.domain())) continue;
            JsonElement original = originals.get(rule.source());
            if (original == null || original.isJsonNull()) {
                throw new IllegalArgumentException("Source no longer exists: " + rule.source());
            }
            if (!hash(original).equals(rule.baselineHash())) {
                throw new IllegalArgumentException("Source changed; review a fresh preview: " + rule.source());
            }
            if ("loot_table".equals(domain)) {
                JsonObject target = entry(original, rule.path());
                if (!editable(target)) {
                    throw new IllegalArgumentException("Unsupported or composite loot entry is read-only: "
                            + rule.source() + " / " + rule.path());
                }
            } else if (!original.isJsonObject()) {
                throw new IllegalArgumentException("Recipe source must be an object: " + rule.source());
            }
        }

        Map<String, JsonElement> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> resource : originals.entrySet()) {
            if (resource.getKey() == null || resource.getValue() == null) {
                throw new IllegalArgumentException("Original resource keys and values cannot be null");
            }
            result.put(resource.getKey(), resource.getValue().deepCopy());
        }
        for (Rule rule : checked) {
            if (!domain.equals(rule.domain())) continue;
            if ("recipe".equals(domain)) {
                result.remove(rule.source());
            } else {
                JsonObject target = entry(result.get(rule.source()), rule.path());
                if ("disable".equals(rule.action())) {
                    // Keep array positions and conditions/functions intact. Quality zero prevents
                    // positive luck from reviving an entry whose base weight has become zero.
                    target.addProperty("weight", 0);
                    target.addProperty("quality", 0);
                } else {
                    target.addProperty("weight", rule.weight());
                }
            }
        }
        return result;
    }

    /** Returns the original direct singleton object; callers decide whether to copy it. */
    public static JsonObject entry(JsonElement table, String path) {
        int[] indices = parsePath(path);
        if (table == null || !table.isJsonObject()) {
            throw new IllegalArgumentException("Loot table is not an object");
        }
        JsonArray pools = array(table.getAsJsonObject().get("pools"), "Loot table pools");
        JsonObject pool = objectAt(pools, indices[0], "pool");
        JsonArray entries = array(pool.get("entries"), "Loot pool entries");
        return objectAt(entries, indices[1], "entry");
    }

    public static boolean editable(JsonObject entry) {
        if (entry == null) return false;
        JsonElement type = entry.get("type");
        return type != null && type.isJsonPrimitive() && type.getAsJsonPrimitive().isString()
                && EDITABLE_TYPES.contains(type.getAsString()) && !entry.has("children");
    }

    public static List<Rule> replace(List<Rule> rules, Rule replacement) {
        List<Rule> checked = checkedRules(rules);
        validateRule(replacement);
        List<Rule> result = new ArrayList<>(checked.size() + 1);
        boolean found = false;
        for (Rule existing : checked) {
            if (existing.key().equals(replacement.key())) {
                result.add(replacement);
                found = true;
            } else {
                result.add(existing);
            }
        }
        if (!found) result.add(replacement);
        return checkedRules(result);
    }

    public static List<Rule> remove(List<Rule> rules, String key) {
        Objects.requireNonNull(key, "Rule key");
        return checkedRules(rules).stream().filter(rule -> !rule.key().equals(key)).toList();
    }

    /** Object keys are recursively sorted. Arrays and JSON number representations are preserved. */
    public static String hash(JsonElement element) {
        if (element == null) throw new IllegalArgumentException("Cannot hash a missing JSON value");
        StringBuilder canonical = new StringBuilder();
        canonical(element, canonical);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("JDK does not provide SHA-256", impossible);
        }
    }

    private static void canonical(JsonElement element, StringBuilder out) {
        if (element.isJsonObject()) {
            out.append('{');
            boolean first = true;
            JsonObject object = element.getAsJsonObject();
            for (String key : new TreeSet<>(object.keySet())) {
                if (!first) out.append(',');
                first = false;
                out.append(JSON.toJson(key)).append(':');
                canonical(object.get(key), out);
            }
            out.append('}');
        } else if (element.isJsonArray()) {
            out.append('[');
            boolean first = true;
            for (JsonElement value : element.getAsJsonArray()) {
                if (!first) out.append(',');
                first = false;
                canonical(value, out);
            }
            out.append(']');
        } else {
            out.append(JSON.toJson(element));
        }
    }

    private static void requireDomain(String domain) {
        if (!DOMAINS.contains(domain == null ? "" : domain)) {
            throw new IllegalArgumentException("Unsupported resource domain: " + domain);
        }
    }

    private static int[] parsePath(String path) {
        Matcher match = DIRECT_PATH.matcher(path == null ? "" : path);
        if (!match.matches()) {
            throw new IllegalArgumentException("Only direct pools/N/entries/N paths are editable");
        }
        try {
            return new int[]{Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2))};
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Loot entry index is too large", e);
        }
    }

    private static JsonArray array(JsonElement value, String description) {
        if (value == null || !value.isJsonArray()) {
            throw new IllegalArgumentException(description + " must be an array");
        }
        return value.getAsJsonArray();
    }

    private static JsonObject objectAt(JsonArray array, int index, String description) {
        if (index < 0 || index >= array.size() || !array.get(index).isJsonObject()) {
            throw new IllegalArgumentException("Missing or malformed loot " + description + " at index " + index);
        }
        return array.get(index).getAsJsonObject();
    }
}
