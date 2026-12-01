package dev.anya.lootrecipe;

import com.google.gson.JsonElement;
import dev.anya.lootrecipe.core.Rule;
import dev.anya.lootrecipe.core.RuleEngine;
import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/** Raw effective resources, captured before manager overrides and grouped by reload identity. */
public final class RuntimeHooks {
    private static volatile List<Rule> rules = List.of();
    private static final Map<ResourceManager, Stage> STAGES = Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile Snapshot published = new Snapshot(Map.of(), Map.of());
    private RuntimeHooks() {}

    public static void setRules(List<Rule> next) { rules = List.copyOf(next); }
    public static List<Rule> rules() { return rules; }

    public static void scan(ResourceManager manager, String directory, Map<ResourceLocation, JsonElement> output) {
        if (!Set.of("recipe", "loot_table", "loot_modifiers").contains(directory)) return;
        Stage stage;
        synchronized (STAGES) { stage = STAGES.computeIfAbsent(manager, ignored -> new Stage(rules)); }
        Map<String, JsonElement> original = new TreeMap<>();
        Map<String, String> sources = new TreeMap<>();
        output.forEach((id, json) -> {
            original.put(id.toString(), json.deepCopy());
            ResourceLocation path = ResourceLocation.fromNamespaceAndPath(id.getNamespace(), directory + "/" + id.getPath() + ".json");
            String pack = manager.getResource(path).map(resource -> resource.sourcePackId()).orElse("unknown source pack");
            sources.put(directory + "|" + id, pack);
        });
        synchronized (stage) {
            stage.originals.put(directory, Map.copyOf(original));
            stage.sources.putAll(sources);
        }
        if (!directory.equals("loot_modifiers")) {
            Map<String, JsonElement> transformed = RuleEngine.apply(directory, original, stage.rules);
            output.clear();
            transformed.forEach((id, json) -> output.put(ResourceLocation.parse(id), json));
        }
    }

    public static Snapshot publish(ResourceManager manager) {
        Snapshot snapshot = captured(manager);
        published = snapshot;
        return snapshot;
    }
    public static Snapshot captured(ResourceManager manager) {
        Stage stage = STAGES.get(manager);
        if (stage == null) throw new IllegalStateException("No captured resource generation; editing remains unavailable");
        synchronized (stage) {
            if (!stage.originals.containsKey("recipe") || !stage.originals.containsKey("loot_table"))
                throw new IllegalStateException("Incomplete resource generation; recipes and loot must belong to the same reload");
            return new Snapshot(Map.copyOf(stage.originals), Map.copyOf(stage.sources));
        }
    }

    public static Map<String, JsonElement> originals(String domain) { return published.originals().getOrDefault(domain, Map.of()); }
    public static Snapshot snapshot() { return published; }
    public record Snapshot(Map<String, Map<String, JsonElement>> originals, Map<String, String> sources) {
        public Map<String, JsonElement> domain(String name) { return originals.getOrDefault(name, Map.of()); }
        public String source(String domain, String id) { return sources.getOrDefault(domain + "|" + id, "unknown"); }
    }
    private static final class Stage {
        final List<Rule> rules;
        final Map<String, Map<String, JsonElement>> originals = new HashMap<>();
        final Map<String, String> sources = new TreeMap<>();
        Stage(List<Rule> rules) { this.rules = List.copyOf(rules); }
    }
}
