package dev.anya.lootrecipe.gametest;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import dev.anya.lootrecipe.ManagerService;
import dev.anya.lootrecipe.RuntimeHooks;
import dev.anya.lootrecipe.core.Rule;
import dev.anya.lootrecipe.core.RuleEngine;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * One sequential hosted integration scenario: no concurrent resource reloads.
 * It rolls real Minecraft tables (including the global-modifier route) and reads
 * the real recipe manager. FakePlayer UI requests exercise server authorization,
 * but are explicitly not a claim of two real network clients or rendered UI QA.
 */
@PrefixGameTestTemplate(false)
public final class ManagerGameTests {
    private static final String SELECTED = id("selected");
    private static final String UNRELATED = id("unrelated");
    private static final String NORMAL_RECIPE = id("relic");
    private static final String CONDITIONAL_RECIPE = id("conditional_relic");
    private static final String FIRST_ENTRY = "pools/0/entries/0";

    @GameTest(templateNamespace = ManagerTestMod.ID, template = "empty", timeoutTicks = 2400)
    public static void actualLootRecipesPermissionsAndRollback(GameTestHelper helper) {
        new Scenario(helper).run();
    }

    private static final class Scenario {
        private final GameTestHelper helper;
        private final MinecraftServer server;
        private final ManagerService service;
        private final CommandSourceStack actor;
        private final FakePlayer denied;
        private final FakePlayer admin;
        private final List<Rule> initial;
        private final ListTag deniedInventory;
        private final ListTag adminInventory;
        private String firstBackup;
        private String weightBackup;
        private String staleToken;
        private long staleVersion;
        private int baselineRelicCount;

        Scenario(GameTestHelper helper) {
            this.helper = helper;
            this.server = helper.getLevel().getServer();
            this.service = ManagerService.get();
            this.actor = server.createCommandSourceStack().withPermission(4);
            this.denied = new FakePlayer(helper.getLevel(),
                    new GameProfile(UUID.fromString("8fa003b9-5cc1-41ba-b1bf-265bf4941cc9"), "LRMDenied"));
            this.admin = new FakePlayer(helper.getLevel(),
                    new GameProfile(UUID.fromString("6393a8bc-b085-46ca-baaa-719cdfe85fc9"), "LRMAdmin"));
            server.getPlayerList().op(admin.getGameProfile());
            this.initial = List.copyOf(service.rules());
            this.deniedInventory = denied.getInventory().save(new ListTag());
            this.adminInventory = admin.getInventory().save(new ListTag());
        }

        void run() {
            CompletableFuture.completedFuture(null)
                .thenRunAsync(this::baselineAndDiscovery, server)
                .thenComposeAsync(v -> invalidBatchIsAtomic(), server)
                .thenRunAsync(this::prepareStalePreview, server)
                .thenComposeAsync(v -> service.apply(actor, with(
                        rule("loot_table", SELECTED, FIRST_ENTRY, "disable", 0),
                        rule("recipe", NORMAL_RECIPE, "", "disable", 0))), server)
                .thenAcceptAsync(backup -> {
                    firstBackup = backup;
                    check(backup != null && !backup.isBlank(), "successful apply supplies a rollback backup");
                    afterDisable();
                    staleAndUnauthorizedApplyAreRejected();
                }, server)
                .thenComposeAsync(v -> server.reloadResources(server.getPackRepository().getSelectedIds()), server)
                .thenRunAsync(() -> {
                    afterDisable();
                    check(service.rules().size() == initial.size() + 2,
                            "normal reload preserves the complete saved rule set");
                    freshActorSeesCurrentRules();
                }, server)
                .thenComposeAsync(v -> service.restore(actor, firstBackup), server)
                .thenRunAsync(this::afterRestore, server)
                .thenComposeAsync(v -> service.apply(actor, with(
                        rule("loot_table", SELECTED, FIRST_ENTRY, "weight", 1))), server)
                .thenAcceptAsync(backup -> {
                    weightBackup = backup;
                    int changedRelics = countAcrossSeeds(SELECTED, ManagerTestMod.RELIC.get());
                    int changedDiamonds = countAcrossSeeds(SELECTED, Items.DIAMOND);
                    check(changedRelics > 0 && changedRelics < baselineRelicCount,
                            "changing relative weight 3 to 1 reduces relic output in the declared fixed-seed sample");
                    check(changedRelics + changedDiamonds == 384,
                            "relative weight adjustment preserves all three rolls and both eligible entries");
                    JsonObject encoded = LootTable.DIRECT_CODEC.encodeStart(
                            RegistryOps.create(JsonOps.INSTANCE, server.reloadableRegistries().lookup()),
                            table(SELECTED)).getOrThrow().getAsJsonObject();
                    JsonObject actualEntry = encoded.getAsJsonArray("pools").get(0).getAsJsonObject()
                            .getAsJsonArray("entries").get(0).getAsJsonObject();
                    // A codec may omit weight 1 because it is the vanilla default.
                    int actualWeight = actualEntry.has("weight") ? actualEntry.get("weight").getAsInt() : 1;
                    check(actualWeight == 1, "actual loaded codec table retains the requested relative weight");
                    check(count(UNRELATED, ManagerTestMod.RELIC.get(), 7) == 1,
                            "weight edit leaves another source for the same item intact");
                    modifierPreserved();
                    recipePresent(NORMAL_RECIPE, true);
                    recipePresent(CONDITIONAL_RECIPE, false);
                }, server)
                .thenComposeAsync(v -> service.restore(actor, weightBackup), server)
                .thenRunAsync(() -> {
                    afterRestore();
                    inventoriesUnchanged();
                    server.getPlayerList().deop(admin.getGameProfile());
                    JsonObject deniedAgain = service.request(admin, request("search", "query", "relic"));
                    error(deniedAgain, "revoked administrator cannot retain editor permissions");
                }, server)
                .whenCompleteAsync((v, failure) -> {
                    // These profiles are disposable test actors, never connected users.
                    server.getPlayerList().deop(admin.getGameProfile());
                    if (failure == null) {
                        helper.succeed();
                    } else {
                        Throwable cause = failure;
                        while (cause instanceof CompletionException && cause.getCause() != null) {
                            cause = cause.getCause();
                        }
                        helper.fail("Loot and Recipe Manager integration: " + cause);
                    }
                }, server);
        }

        private void baselineAndDiscovery() {
            check(initial.isEmpty(), "test run starts with an empty manager override set");
            check(RuntimeHooks.originals("loot_table").containsKey(SELECTED),
                    "real datapack loading was captured by the scanDirectory mixin");
            baselineRelicCount = countAcrossSeeds(SELECTED, ManagerTestMod.RELIC.get());
            check(baselineRelicCount > 0,
                    "baseline modded relic is generated by its selected pool");
            check(countAcrossSeeds(SELECTED, Items.DIAMOND) > 0,
                    "baseline same pool also produces its related diamond entry");
            check(count(UNRELATED, ManagerTestMod.RELIC.get(), 5) == 1,
                    "unrelated source supplies the same modded item");
            modifierPreserved();
            check(count(id("nested"), ManagerTestMod.RELIC.get(), 5) == 1,
                    "nested-table fixture follows its real child table");
            check(countAcrossSeeds(id("tagged"), ManagerTestMod.RELIC.get()) > 0,
                    "expanded item tag includes the modded relic");
            check(countAcrossSeeds(id("tagged"), Items.DIAMOND) > 0,
                    "expanded optional tag retains the other real item");
            check(countAcrossSeeds(id("conditional"), ManagerTestMod.RELIC.get()) == 0,
                    "false loot condition remains effective");
            recipePresent(NORMAL_RECIPE, true);
            recipePresent(CONDITIONAL_RECIPE, false);

            JsonObject deniedSearch = service.request(denied, request("search", "query", "relic"));
            error(deniedSearch, "ordinary player cannot browse the server editor");
            JsonObject search = service.request(admin, request("search", "query", "relic"));
            success(search, "operator searches by item name");
            contains(search, id("relic"), "item-name query locates the modded item");
            JsonObject registrySearch = service.request(admin, request("search", "query", id("relic")));
            success(registrySearch, "operator searches by exact registry ID");
            contains(registrySearch, id("relic"), "registry query locates the exact modded item");

            JsonObject sources = service.request(admin, request("sources", "item", id("relic")));
            success(sources, "source navigation succeeds");
            contains(sources, SELECTED, "selected table is discoverable for the item");
            contains(sources, UNRELATED, "another source for the same item is discoverable");
            contains(sources, NORMAL_RECIPE, "recipe is discoverable for the item");
            JsonObject poolQuery = request("pool", "source", SELECTED);
            poolQuery.addProperty("pool", 0);
            JsonObject pool = service.request(admin, poolQuery);
            success(pool, "same-pool navigation succeeds");
            contains(pool, id("relic"), "same-pool view retains selected item");
            contains(pool, "minecraft:diamond", "same-pool view exposes related diamond");

            JsonObject conditional = service.request(admin,
                    request("entry", "source", id("conditional"), "path", FIRST_ENTRY));
            success(conditional, "conditional source remains inspectable");
            containsAny(conditional, List.of("conditional", "unknown"),
                    "conditional source does not claim unconditional exact odds");
            JsonObject opaque = service.request(admin,
                    request("entry", "source", id("dynamic"), "path", FIRST_ENTRY));
            success(opaque, "opaque dynamic source remains inspectable");
            containsAny(opaque, List.of("read-only", "readonly", "unsupported"),
                    "opaque dynamic entry is labelled read-only or unsupported");
            inventoriesUnchanged();
        }

        private CompletableFuture<Void> invalidBatchIsAtomic() {
            long beforeVersion = service.version();
            CompletableFuture<String> attempted;
            try {
                attempted = service.apply(actor, with(
                        rule("recipe", NORMAL_RECIPE, "", "disable", 0),
                        rule("loot_table", SELECTED, FIRST_ENTRY, "weight", -1)));
            } catch (RuntimeException expected) {
                attempted = CompletableFuture.failedFuture(expected);
            }
            return attempted.handleAsync((backup, failure) -> {
                check(failure != null, "invalid weight rejects the entire proposed batch");
                check(service.version() == beforeVersion, "rejected batch does not change revision");
                check(service.rules().equals(initial), "rejected batch does not save a partial rule set");
                recipePresent(NORMAL_RECIPE, true);
                check(countAcrossSeeds(SELECTED, ManagerTestMod.RELIC.get()) > 0,
                        "rejected batch preserves actual loot");
                return null;
            }, server);
        }

        private void prepareStalePreview() {
            staleVersion = service.version();
            JsonObject preview = request("preview", "domain", "loot_table", "source", SELECTED,
                    "path", FIRST_ENTRY, "operation", "weight");
            preview.addProperty("value", 9);
            preview.addProperty("version", staleVersion);
            JsonObject view = service.request(admin, preview);
            success(view, "authorized edit produces a preview");
            check(view.has("previewToken"), "preview has a server-issued apply token");
            staleToken = view.get("previewToken").getAsString();
            check(!staleToken.isBlank(), "preview apply token is nonempty");
            JsonObject deniedPreview = service.request(denied, preview);
            error(deniedPreview, "ordinary player cannot create an edit preview");
        }

        private void staleAndUnauthorizedApplyAreRejected() {
            long committedVersion = service.version();
            JsonObject apply = request("apply", "token", staleToken);
            apply.addProperty("version", staleVersion);
            error(service.request(admin, apply), "stale preview token cannot overwrite a newer revision");
            error(service.request(denied, apply), "ordinary player cannot apply another actor's preview");
            check(service.version() == committedVersion, "rejected apply attempts preserve revision");
            afterDisable();
        }

        private void freshActorSeesCurrentRules() {
            // Reconstruct the server-side actor without carrying over any UI state.
            // This verifies fresh views, not a real TCP disconnect/reconnect.
            FakePlayer returning = new FakePlayer(helper.getLevel(), admin.getGameProfile());
            JsonObject view = service.request(returning,
                    request("entry", "source", SELECTED, "path", FIRST_ENTRY));
            success(view, "fresh actor can request authoritative post-reload state");
            containsAny(view, List.of("disabled", "restore"),
                    "fresh actor sees the active disabled entry rather than stale enabled state");
        }

        private void afterDisable() {
            check(countAcrossSeeds(SELECTED, ManagerTestMod.RELIC.get()) == 0,
                    "disabled source entry cannot produce the modded relic");
            check(countAcrossSeeds(SELECTED, Items.DIAMOND) == 384,
                    "selected pool's other entry receives its three unchanged rolls");
            check(count(UNRELATED, ManagerTestMod.RELIC.get(), 7) == 1,
                    "selected source disable preserves the unrelated item source");
            check(count(id("nested"), ManagerTestMod.RELIC.get(), 7) == 1,
                    "an unaffected nested-table route still produces the item");
            check(countAcrossSeeds(id("conditional"), ManagerTestMod.RELIC.get()) == 0,
                    "loot conditions are preserved across the transaction");
            modifierPreserved();
            recipePresent(NORMAL_RECIPE, false);
            recipePresent(CONDITIONAL_RECIPE, false);
            inventoriesUnchanged();
        }

        private void afterRestore() {
            check(service.rules().equals(initial), "rollback restores the original complete rule set");
            check(countAcrossSeeds(SELECTED, ManagerTestMod.RELIC.get()) > 0,
                    "rollback restores actual selected-source loot generation");
            check(countAcrossSeeds(SELECTED, Items.DIAMOND) > 0,
                    "rollback preserves original sibling loot");
            recipePresent(NORMAL_RECIPE, true);
            recipePresent(CONDITIONAL_RECIPE, false);
            check(countAcrossSeeds(id("conditional"), ManagerTestMod.RELIC.get()) == 0,
                    "rollback does not bypass an original false loot condition");
            modifierPreserved();
            inventoriesUnchanged();
        }

        private void modifierPreserved() {
            check(count(SELECTED, Items.GOLD_NUGGET, 73) == 1,
                    "existing scoped global loot modifier still contributes its gold nugget");
            check(count(UNRELATED, Items.GOLD_NUGGET, 73) == 0,
                    "existing global modifier remains scoped to its selected source");
        }

        private Rule rule(String domain, String source, String path, String action, int weight) {
            JsonElement original = RuntimeHooks.originals(domain).get(source);
            check(original != null, "captured original exists for " + source);
            return new Rule(domain, source, path, action, weight, RuleEngine.hash(original));
        }

        private List<Rule> with(Rule... additions) {
            List<Rule> rules = new ArrayList<>(initial);
            rules.addAll(List.of(additions));
            return rules;
        }

        private LootTable table(String id) {
            return server.reloadableRegistries().getLootTable(
                    ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.parse(id)));
        }

        private int count(String id, Item item, long seed) {
            LootParams params = new LootParams.Builder(helper.getLevel())
                    .withParameter(LootContextParams.ORIGIN, Vec3.ZERO)
                    .create(LootContextParamSets.CHEST);
            return table(id).getRandomItems(params, seed).stream()
                    .filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
        }

        private int countAcrossSeeds(String id, Item item) {
            int total = 0;
            // Explicit deterministic sample for baseline existence and behavioral
            // comparisons. This is not an estimator of exact table probability.
            for (long seed = 1; seed <= 128; seed++) total += count(id, item, seed);
            return total;
        }

        private void recipePresent(String id, boolean expected) {
            check(server.getRecipeManager().byKey(ResourceLocation.parse(id)).isPresent() == expected,
                    "actual recipe manager presence for " + id + " must be " + expected);
            Item ingredient = id.equals(NORMAL_RECIPE) ? Items.DIAMOND : Items.DIRT;
            CraftingInput input = CraftingInput.of(1, 1, List.of(new ItemStack(ingredient)));
            var match = server.getRecipeManager().getRecipesFor(RecipeType.CRAFTING, input, helper.getLevel())
                    .stream().filter(holder -> holder.id().toString().equals(id)).findFirst();
            check(match.isPresent() == expected,
                    "actual crafting match for " + id + " must be " + expected);
            if (expected) {
                ItemStack assembled = match.orElseThrow().value().assemble(input, server.registryAccess());
                check(assembled.is(ManagerTestMod.RELIC.get()) && assembled.getCount() == 1,
                        "actual fixture crafting assembles one modded relic");
            }
        }

        private void inventoriesUnchanged() {
            check(deniedInventory.equals(denied.getInventory().save(new ListTag())),
                    "ordinary player's inventory is unchanged");
            check(adminInventory.equals(admin.getInventory().save(new ListTag())),
                    "administrator's inventory is unchanged");
        }

        private void success(JsonObject result, String message) {
            check(!isError(result), message + ": " + result);
        }

        private void error(JsonObject result, String message) {
            check(isError(result), message + ": " + result);
        }

        private boolean isError(JsonObject result) {
            return result.has("error") || (result.has("status") &&
                    "error".equalsIgnoreCase(result.get("status").getAsString()));
        }

        private void contains(JsonObject result, String text, String message) {
            check(result.toString().contains(text), message + ": " + result);
        }

        private void containsAny(JsonObject result, List<String> words, String message) {
            String encoded = result.toString().toLowerCase(java.util.Locale.ROOT);
            check(words.stream().anyMatch(encoded::contains), message + ": " + result);
        }

        private void check(boolean condition, String message) {
            helper.assertTrue(condition, message);
        }
    }

    private static JsonObject request(String action, String... pairs) {
        JsonObject object = new JsonObject();
        object.addProperty("action", action);
        object.addProperty("page", 0);
        for (int i = 0; i < pairs.length; i += 2) object.addProperty(pairs[i], pairs[i + 1]);
        return object;
    }

    private static String id(String path) {
        return ManagerTestMod.ID + ":" + path;
    }
}
