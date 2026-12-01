package dev.anya.lootrecipe;

import com.google.gson.*;
import dev.anya.lootrecipe.core.Rule;
import dev.anya.lootrecipe.core.RuleEngine;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;

/** Discovery is deliberately limited to captured JSON plus the loaded item/recipe registries. */
public final class Catalog {
    public record ItemInfo(String id, String name) {}
    public record Source(String domain, String id, String path, String kind, String note) {}
    private final MinecraftServer server;
    private final RuntimeHooks.Snapshot snapshot;
    private final List<ItemInfo> items;
    private final Map<String, Set<String>> tagCache = new HashMap<>();
    public Catalog(MinecraftServer server, RuntimeHooks.Snapshot snapshot) {
        this.server = server; this.snapshot = snapshot;
        List<ItemInfo> all = new ArrayList<>();
        BuiltInRegistries.ITEM.entrySet().forEach(e -> {
            String id = e.getKey().location().toString();
            String name = new ItemStack(e.getValue()).getHoverName().getString();
            all.add(new ItemInfo(id, name));
        });
        all.sort(Comparator.comparing(ItemInfo::id)); items = List.copyOf(all);
    }
    public List<ItemInfo> search(String query) {
        String q = query.trim().toLowerCase(Locale.ROOT);
        return items.stream().filter(i -> i.id().toLowerCase(Locale.ROOT).contains(q)
                || i.name().toLowerCase(Locale.ROOT).contains(q)
                || i.id().replace('_', ' ').toLowerCase(Locale.ROOT).contains(q)).toList();
    }
    public String itemName(String id) { return items.stream().filter(i -> i.id().equals(id)).map(ItemInfo::name).findFirst().orElse(id); }
    public JsonElement original(String domain, String id) {
        JsonElement result = snapshot.domain(domain).get(id);
        if (result == null) throw new IllegalArgumentException("Source is not in this captured resource generation: " + id);
        return result;
    }
    public String sourcePack(String domain, String id) { return snapshot.source(domain, id); }
    public Map<String, JsonElement> originals(String domain) { return snapshot.domain(domain); }
    public List<Source> sources(String item) {
        ResourceLocation itemId = ResourceLocation.tryParse(item);
        if (itemId == null || !BuiltInRegistries.ITEM.containsKey(itemId)) throw new IllegalArgumentException("Unknown item registry ID");
        List<Source> found = new ArrayList<>();
        Set<String> recipes = new HashSet<>();
        server.getRecipeManager().getRecipes().forEach(holder -> {
            try {
                if (BuiltInRegistries.ITEM.getKey(holder.value().getResultItem(server.registryAccess()).getItem()).toString().equals(item)) {
                    recipes.add(holder.id().toString());
                }
            } catch (RuntimeException ignored) { /* Dynamic results remain unknown. */ }
        });
        snapshot.domain("recipe").forEach((id, json) -> { if (resultContains(json, item)) recipes.add(id); });
        for (String id : recipes) {
            boolean captured = snapshot.domain("recipe").containsKey(id);
            boolean active = server.getRecipeManager().byKey(ResourceLocation.parse(id)).isPresent();
            found.add(new Source("recipe", id, "", "recipe", (active ? "Loaded" : "Inactive; original conditions or manager override apply")
                    + (captured ? "" : "; generated recipe, read-only")));
        }
        snapshot.domain("loot_table").forEach((id, json) -> {
            if (!json.isJsonObject()) return;
            JsonArray pools = array(json.getAsJsonObject(), "pools");
            for (int p = 0; p < pools.size(); p++) {
                if (!pools.get(p).isJsonObject()) continue;
                JsonArray entries = array(pools.get(p).getAsJsonObject(), "entries");
                for (int e = 0; e < entries.size(); e++) {
                    if (!entries.get(e).isJsonObject()) continue;
                    JsonObject entry = entries.get(e).getAsJsonObject();
                    if (contains(entry, item, new HashSet<>(), 0)) {
                        String type = JsonViews.str(json.getAsJsonObject(), "type", "unknown");
                        String kind = type.contains("chest") ? "chest loot" : type.contains("entity") ? "entity loot" : "other loot";
                        String note = entrySummary(entry);
                        if (!RuleEngine.editable(entry)) note += "; read-only structure";
                        found.add(new Source("loot_table", id, "pools/" + p + "/entries/" + e, kind, note));
                    }
                }
            }
        });
        snapshot.domain("loot_modifiers").forEach((id, json) -> {
            if (hasLiteral(json, item)) found.add(new Source("loot_modifiers", id, "", "modifier (read-only)",
                    "JSON mentions this item; enabled state and runtime effect unverified"));
        });
        found.sort(Comparator.comparing(Source::kind).thenComparing(Source::id).thenComparing(Source::path));
        return found;
    }
    private boolean resultContains(JsonElement json, String item) {
        if (!json.isJsonObject()) return false;
        JsonObject o = json.getAsJsonObject();
        return o.has("result") && hasLiteral(o.get("result"), item);
    }
    public Set<String> tagItems(String tag) {
        return tagCache.computeIfAbsent(tag, key -> {
            Set<String> ids = new TreeSet<>(); ResourceLocation id = ResourceLocation.tryParse(key);
            if (id != null) BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, id)).ifPresent(holders ->
                    holders.forEach(holder -> ids.add(BuiltInRegistries.ITEM.getKey(holder.value()).toString())));
            return Collections.unmodifiableSet(ids);
        });
    }
    private boolean contains(JsonElement json, String item, Set<String> visited, int depth) {
        if (depth > 32 || !json.isJsonObject()) return false;
        JsonObject o = json.getAsJsonObject(); String type = JsonViews.str(o, "type", "");
        if (type.equals("minecraft:item")) return item.equals(JsonViews.str(o, "name", ""));
        if (type.equals("minecraft:tag")) return tagItems(JsonViews.str(o, "name", "")).contains(item);
        if (type.equals("minecraft:loot_table") && o.has("value")) {
            JsonElement value = o.get("value");
            if (value.isJsonPrimitive()) {
                String id = value.getAsString();
                if (!visited.add(id)) return false;
                JsonElement child = snapshot.domain("loot_table").get(id);
                boolean matches = child != null && containsTable(child, item, visited, depth + 1);
                visited.remove(id); return matches;
            }
            return containsTable(value, item, visited, depth + 1);
        }
        for (JsonElement child : array(o, "children")) if (contains(child, item, visited, depth + 1)) return true;
        return false;
    }
    private boolean containsTable(JsonElement json, String item, Set<String> visited, int depth) {
        if (depth > 32 || !json.isJsonObject()) return false;
        for (JsonElement pool : array(json.getAsJsonObject(), "pools")) {
            if (pool.isJsonObject()) for (JsonElement entry : array(pool.getAsJsonObject(), "entries"))
                if (contains(entry, item, visited, depth + 1)) return true;
        }
        return false;
    }
    public List<String> parents(String child) {
        List<String> result = new ArrayList<>();
        snapshot.domain("loot_table").forEach((id, json) -> { if (referenceTo(json, child)) result.add(id); });
        Collections.sort(result); return result;
    }
    private boolean referenceTo(JsonElement json, String child) {
        if (json.isJsonObject()) {
            JsonObject o = json.getAsJsonObject();
            if (JsonViews.str(o, "type", "").equals("minecraft:loot_table") && child.equals(JsonViews.str(o, "value", ""))) return true;
            for (var e : o.entrySet()) if (referenceTo(e.getValue(), child)) return true;
        } else if (json.isJsonArray()) for (JsonElement e : json.getAsJsonArray()) if (referenceTo(e, child)) return true;
        return false;
    }
    public static boolean hasLiteral(JsonElement json, String needle) {
        if (json == null) return false;
        if (json.isJsonPrimitive()) return json.getAsJsonPrimitive().isString() && json.getAsString().equals(needle);
        if (json.isJsonArray()) { for (JsonElement e : json.getAsJsonArray()) if (hasLiteral(e, needle)) return true; }
        if (json.isJsonObject()) { for (var e : json.getAsJsonObject().entrySet()) if (hasLiteral(e.getValue(), needle)) return true; }
        return false;
    }
    public static JsonArray array(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonArray() ? object.getAsJsonArray(key) : new JsonArray();
    }
    public String entrySummary(JsonObject entry) {
        String type = JsonViews.str(entry, "type", "unknown");
        return switch (type) {
            case "minecraft:item" -> JsonViews.str(entry, "name", "unknown item");
            case "minecraft:empty" -> "Empty outcome";
            case "minecraft:tag" -> "Tag #" + JsonViews.str(entry, "name", "unknown") + " (" + tagItems(JsonViews.str(entry, "name", "")).size() + " loaded members; whole tag entry)";
            case "minecraft:loot_table" -> "Nested table " + JsonViews.str(entry, "value", "inline table") + " (all its outputs)";
            default -> type + " (compound, dynamic or custom; read-only)";
        };
    }
    public List<String> progressionWarnings(String domain, String source, String path) {
        List<String> warnings = new ArrayList<>();
        warnings.add("Progression: recipes, advancements, quests and scripted mechanics may depend on this source. Quest eligibility and player inventories are never changed by this tool.");
        Set<String> targets = new HashSet<>();
        JsonElement json = original(domain, source);
        if (domain.equals("recipe") && json.isJsonObject()) {
            JsonElement result = json.getAsJsonObject().get("result");
            for (ItemInfo item : items) if (hasLiteral(result, item.id())) targets.add(item.id());
        } else if (domain.equals("loot_table")) {
            JsonObject e = RuleEngine.entry(json, path);
            if (JsonViews.str(e,"type","").equals("minecraft:item")) targets.add(JsonViews.str(e,"name",""));
        }
        for (String target : targets) {
            long consumers = snapshot.domain("recipe").values().stream().filter(v -> {
                if (!v.isJsonObject()) return false;
                JsonObject o = v.getAsJsonObject().deepCopy(); o.remove("result"); return hasLiteral(o, target);
            }).count();
            if (consumers > 0) warnings.add(target + " is referenced by " + consumers + " recipe resource(s) outside their result field; tag/dynamic consumers may add more.");
            if (target.equals("simplyswords:waxweaver") || target.equals("simplyswords:wickpiercer"))
                warnings.add("Audited Unyielding 1.0.15 snapshot includes a quest requiring " + target + ". This is snapshot evidence; live quest state is unverified. See docs/unyielding-rule-audit.md.");
        }
        return warnings;
    }
    public JsonObject exportSnapshot(List<Rule> rules) {
        JsonObject export = new JsonObject(); export.addProperty("schemaVersion", 1);
        export.addProperty("scope", "Captured effective JSON before manager overrides; programmatic/scripted sources incomplete");
        JsonObject domains = new JsonObject();
        for (String domain : List.of("recipe", "loot_table", "loot_modifiers")) {
            JsonObject entries = new JsonObject();
            for (var e : new TreeMap<>(snapshot.domain(domain)).entrySet()) {
                JsonObject source = new JsonObject(); source.addProperty("pack", sourcePack(domain,e.getKey()));
                source.addProperty("canonicalJsonSha256", RuleEngine.hash(e.getValue())); source.add("original", e.getValue().deepCopy()); entries.add(e.getKey(), source);
            }
            domains.add(domain, entries);
        }
        export.add("sources", domains); JsonArray r = new JsonArray(); rules.forEach(rule -> r.add(rule.toJson())); export.add("managerRules",r);
        JsonArray packs = new JsonArray(); server.getPackRepository().getSelectedIds().forEach(packs::add); export.add("selectedPacks",packs);
        return export;
    }
}
