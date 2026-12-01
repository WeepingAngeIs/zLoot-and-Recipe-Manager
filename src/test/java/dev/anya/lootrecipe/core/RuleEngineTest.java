package dev.anya.lootrecipe.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RuleEngineTest {
    private static final String SOURCE = "fixturemod:chests/selected";
    private static final String PATH = "pools/0/entries/0";

    private static JsonObject table() {
        return JsonParser.parseString("""
                {
                  "type":"minecraft:chest",
                  "pools":[
                    {"rolls":2,"entries":[
                      {"type":"minecraft:item","name":"fixturemod:weapon","weight":7,"quality":3,
                       "conditions":[{"condition":"minecraft:random_chance","chance":0.5}],
                       "functions":[{"function":"minecraft:set_count","count":2}]},
                      {"type":"minecraft:item","name":"fixturemod:other_weapon","weight":5}
                    ]},
                    {"rolls":1,"entries":[
                      {"type":"minecraft:item","name":"fixturemod:weapon","weight":9}
                    ]}
                  ]
                }
                """).getAsJsonObject();
    }

    private static Rule rule(JsonElement source, String action, int weight) {
        return new Rule("loot_table", SOURCE, PATH, action, weight, RuleEngine.hash(source));
    }

    @Test
    void canonicalHashIgnoresObjectOrderButPreservesArrayOrder() {
        JsonElement a = JsonParser.parseString("{\"b\":{\"z\":2,\"a\":1},\"a\":[1,2]}");
        JsonElement b = JsonParser.parseString("{\"a\":[1,2],\"b\":{\"a\":1,\"z\":2}}");
        JsonElement c = JsonParser.parseString("{\"a\":[2,1],\"b\":{\"a\":1,\"z\":2}}");
        assertEquals(RuleEngine.hash(a), RuleEngine.hash(b));
        assertNotEquals(RuleEngine.hash(a), RuleEngine.hash(c));
        assertTrue(RuleEngine.hash(a).matches("[0-9a-f]{64}"));
    }

    @Test
    void disablingZerosQualityPreservesIndicesAndEveryOtherSource() {
        JsonObject original = table();
        JsonObject snapshot = original.deepCopy();
        Map<String, JsonElement> result = RuleEngine.apply("loot_table",
                Map.of(SOURCE, original, "fixturemod:chests/untouched", original),
                List.of(rule(original, "disable", 0)));
        JsonObject disabled = RuleEngine.entry(result.get(SOURCE), PATH);
        assertEquals(0, disabled.get("weight").getAsInt());
        assertEquals(0, disabled.get("quality").getAsInt());
        JsonObject expected = snapshot.deepCopy();
        RuleEngine.entry(expected, PATH).addProperty("weight", 0);
        RuleEngine.entry(expected, PATH).addProperty("quality", 0);
        assertEquals(expected, result.get(SOURCE));
        assertEquals(snapshot, result.get("fixturemod:chests/untouched"));
        assertEquals(snapshot, original);
        assertEquals(2, result.get(SOURCE).getAsJsonObject().getAsJsonArray("pools")
                .get(0).getAsJsonObject().getAsJsonArray("entries").size());
    }

    @Test
    void weightTargetsOneDirectEntryAndDoesNotChangeQualityOrConditions() {
        JsonObject original = table();
        JsonObject expected = original.deepCopy();
        RuleEngine.entry(expected, PATH).addProperty("weight", 17);
        Map<String, JsonElement> result = RuleEngine.apply("loot_table", Map.of(SOURCE, original),
                List.of(rule(original, "weight", 17)));
        assertEquals(expected, result.get(SOURCE));
        assertEquals(3, RuleEngine.entry(result.get(SOURCE), PATH).get("quality").getAsInt());
        assertEquals(7, RuleEngine.entry(original, PATH).get("weight").getAsInt());
        result.get(SOURCE).getAsJsonObject().addProperty("changed_by_caller", true);
        assertFalse(original.has("changed_by_caller"));
    }

    @Test
    void weightZeroRetainsQualityAndIsDifferentFromDisable() {
        JsonObject original = table();
        Map<String, JsonElement> result = RuleEngine.apply("loot_table", Map.of(SOURCE, original),
                List.of(rule(original, "weight", 0)));
        assertEquals(0, RuleEngine.entry(result.get(SOURCE), PATH).get("weight").getAsInt());
        assertEquals(3, RuleEngine.entry(result.get(SOURCE), PATH).get("quality").getAsInt());
    }

    @Test
    void recipeDisableAndRemovingManagerRuleRestoreOnlyBaseline() {
        JsonElement recipe = JsonParser.parseString("{\"type\":\"minecraft:crafting_shapeless\",\"result\":{\"id\":\"fixturemod:weapon\"}}");
        Rule disabled = new Rule("recipe", "fixturemod:weapon", "", "disable", 0, RuleEngine.hash(recipe));
        Map<String, JsonElement> base = Map.of("fixturemod:weapon", recipe, "fixturemod:other", recipe);
        Map<String, JsonElement> changed = RuleEngine.apply("recipe", base, List.of(disabled));
        assertFalse(changed.containsKey("fixturemod:weapon"));
        assertTrue(changed.containsKey("fixturemod:other"));
        assertEquals(2, base.size());
        assertEquals(base, RuleEngine.apply("recipe", base, RuleEngine.remove(List.of(disabled), disabled.key())));
        assertFalse(RuleEngine.apply("recipe", Map.of("fixturemod:other", recipe), List.of())
                .containsKey("fixturemod:weapon")); // Missing external recipes are never invented.
    }

    @Test
    void anyStaleOrDuplicateTargetRejectsWholeBatchWithoutMutatingOriginals() {
        JsonObject original = table();
        String before = original.toString();
        Rule first = rule(original, "disable", 0);
        Rule stale = new Rule("loot_table", SOURCE, "pools/0/entries/1", "weight", 2, "0".repeat(64));
        assertThrows(IllegalArgumentException.class,
                () -> RuleEngine.apply("loot_table", Map.of(SOURCE, original), List.of(first, stale)));
        assertEquals(before, original.toString());
        assertThrows(IllegalArgumentException.class,
                () -> RuleEngine.apply("loot_table", Map.of(SOURCE, original), List.of(first, first)));
        assertEquals(before, original.toString());
        Rule missing = new Rule("loot_table", "fixturemod:missing", PATH, "disable", 0, RuleEngine.hash(original));
        assertThrows(IllegalArgumentException.class,
                () -> RuleEngine.apply("loot_table", Map.of(SOURCE, original), List.of(first, missing)));
        assertEquals(before, original.toString());
    }

    @Test
    void customAndCompositeEntriesAreReadOnlyAndNestedPathsAreRejected() {
        for (String type : List.of("fixturemod:scripted", "minecraft:alternatives", "minecraft:sequence", "minecraft:group")) {
            JsonObject original = table();
            RuleEngine.entry(original, PATH).addProperty("type", type);
            assertFalse(RuleEngine.editable(RuleEngine.entry(original, PATH)));
            Rule rule = rule(original, "disable", 0);
            assertThrows(IllegalArgumentException.class,
                    () -> RuleEngine.apply("loot_table", Map.of(SOURCE, original), List.of(rule)));
        }
        for (String type : List.of("minecraft:item", "minecraft:tag", "minecraft:loot_table", "minecraft:empty")) {
            JsonObject entry = new JsonObject();
            entry.addProperty("type", type);
            assertTrue(RuleEngine.editable(entry));
        }
        for (String path : List.of("pools/0/entries/0/children/0", "../rules.json", "/pools/0/entries/0",
                "pools/-1/entries/0", "pools/00/entries/0", "pools/99999999999999999/entries/0")) {
            assertThrows(IllegalArgumentException.class, () -> RuleEngine.entry(table(), path));
        }
        assertThrows(IllegalArgumentException.class, () -> RuleEngine.entry(table(), "pools/8/entries/0"));
        assertThrows(IllegalArgumentException.class, () -> RuleEngine.entry(table(), "pools/0/entries/8"));
    }

    @Test
    void ruleJsonIsStrictAndWeightBoundsAreEnforced() {
        Rule valid = rule(table(), "weight", RuleEngine.MAX_WEIGHT);
        assertEquals(valid, Rule.fromJson(valid.toJson()));
        JsonObject fractional = valid.toJson();
        fractional.addProperty("weight", 0.5);
        assertThrows(IllegalArgumentException.class, () -> Rule.fromJson(fractional));
        JsonObject unknown = valid.toJson();
        unknown.addProperty("weigth", 4);
        assertThrows(IllegalArgumentException.class, () -> Rule.fromJson(unknown));
        assertThrows(IllegalArgumentException.class, () -> RuleEngine.validateRule(rule(table(), "weight", -1)));
        assertThrows(IllegalArgumentException.class, () -> RuleEngine.validateRule(rule(table(), "weight", 1_000_001)));
        assertThrows(IllegalArgumentException.class, () -> RuleEngine.validateRule(rule(table(), "disable", 1)));
        assertThrows(IllegalArgumentException.class, () -> RuleEngine.validateRule(new Rule("recipe", SOURCE,
                "", "weight", 2, valid.baselineHash())));
        assertThrows(IllegalArgumentException.class, () -> RuleEngine.validateRule(new Rule("loot_table", "bad|id",
                PATH, "disable", 0, valid.baselineHash())));
    }

    @Test
    void replaceAndRemoveAreImmutableAndKeepOneRulePerTarget() {
        Rule old = rule(table(), "weight", 2);
        Rule replacement = rule(table(), "disable", 0);
        List<Rule> original = List.of(old);
        List<Rule> updated = RuleEngine.replace(original, replacement);
        assertEquals(List.of(old), original);
        assertEquals(List.of(replacement), updated);
        assertThrows(UnsupportedOperationException.class, () -> updated.add(old));
        assertTrue(RuleEngine.remove(updated, replacement.key()).isEmpty());
    }
}
