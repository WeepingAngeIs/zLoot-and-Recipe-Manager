package dev.anya.lootrecipe.gametest;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import dev.anya.lootrecipe.ManagerService;
import dev.anya.lootrecipe.RuntimeHooks;
import dev.anya.lootrecipe.core.Rule;
import dev.anya.lootrecipe.core.RuleEngine;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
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
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.tags.TagKey;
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
import net.neoforged.fml.loading.FMLPaths;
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
        GameTestPacing.beginScenario();
        try {
            new Scenario(helper).run();
        } catch (RuntimeException | Error failure) {
            GameTestPacing.endScenario();
            throw failure;
        }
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
        private final List<String> passedChecks = new ArrayList<>();
        private final List<String> completedStages = new ArrayList<>();
        private final Path resultFile = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize()
                .resolve("gametest-results.json");
        private final long startedNanos = System.nanoTime();
        private final long initialPacedWaitCalls = GameTestPacing.waitCalls();
        private final long initialWaitNanos = GameTestPacing.totalWaitNanos();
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
            // GameTestServer's default operator level is 0, so op(profile) is
            // insufficient. Assign only this disposable actor the actual level
            // required by production; do not override its permission method.
            server.getPlayerList().getOps().add(new ServerOpListEntry(admin.getGameProfile(), 2, false));
            this.initial = List.copyOf(service.rules());
            this.deniedInventory = denied.getInventory().save(new ListTag());
            this.adminInventory = admin.getInventory().save(new ListTag());
        }

        void run() {
            try {
                Files.deleteIfExists(resultFile);
            } catch (IOException failure) {
                helper.fail("Cannot clear prior GameTest scenario evidence: " + failure);
                return;
            }
            CompletableFuture.completedFuture(null)
                .thenRunAsync(this::baselineAndDiscovery, server)
                .thenRunAsync(() -> completedStages.add("baseline_and_discovery"), server)
                .thenComposeAsync(v -> invalidBatchIsAtomic(), server)
                .thenRunAsync(() -> completedStages.add("invalid_batch_atomicity"), server)
                .thenRunAsync(this::prepareStalePreview, server)
                .thenRunAsync(() -> completedStages.add("preview_and_permissions"), server)
                .thenComposeAsync(v -> service.apply(actor, with(
                        rule("loot_table", SELECTED, FIRST_ENTRY, "disable", 0),
                        rule("recipe", NORMAL_RECIPE, "", "disable", 0))), server)
                .thenAcceptAsync(backup -> {
                    firstBackup = backup;
                    check(backup != null && !backup.isBlank(), "successful apply supplies a rollback backup");
                    afterDisable();
                    staleAndUnauthorizedApplyAreRejected();
                    completedStages.add("specific_source_and_recipe_disable");
                }, server)
                .thenComposeAsync(v -> server.reloadResources(server.getPackRepository().getSelectedIds()), server)
                .thenRunAsync(() -> {
                    afterDisable();
                    check(service.rules().size() == initial.size() + 2,
                            "normal reload preserves the complete saved rule set");
                    freshActorSeesCurrentRules();
                    completedStages.add("normal_reload_and_fresh_actor_state");
                }, server)
                .thenComposeAsync(v -> service.restore(actor, firstBackup), server)
                .thenRunAsync(this::afterRestore, server)
                .thenRunAsync(() -> completedStages.add("first_rollback"), server)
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
                            RegistryOps.create(JsonOps.INSTANCE, server.getServerResources().managers().getRegistryLookup()),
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
                    completedStages.add("relative_weight_change");
                }, server)
                .thenComposeAsync(v -> service.restore(actor, weightBackup), server)
                .thenRunAsync(() -> {
                    afterRestore();
                    inventoriesUnchanged();
                    server.getPlayerList().deop(admin.getGameProfile());
                    JsonObject deniedAgain = service.request(admin, request("search", "query", "relic"));
                    error(deniedAgain, "revoked administrator cannot retain editor permissions");
                    completedStages.add("second_rollback_inventory_and_permission_revocation");
                }, server)
                .whenCompleteAsync((v, failure) -> {
                    // These profiles are disposable test actors, never connected users.
                    Throwable outcome = failure;
                    try {
                        server.getPlayerList().deop(admin.getGameProfile());
                    } catch (RuntimeException cleanupFailure) {
                        if (outcome == null) outcome = cleanupFailure;
                        else outcome.addSuppressed(cleanupFailure);
                    }
                    try {
                        writeResult(outcome);
                    } catch (IOException reportFailure) {
                        if (outcome == null) outcome = reportFailure;
                        else outcome.addSuppressed(reportFailure);
                    }
                    if (outcome == null) {
                        helper.succeed();
                        GameTestPacing.endScenario();
                        GameTestWatchdog.scenarioCompleted();
                    } else {
                        Throwable cause = outcome;
                        while (cause instanceof CompletionException && cause.getCause() != null) {
                            cause = cause.getCause();
                        }
                        // fail() throws; execute it through the test scheduler so
                        // GameTestInfo records it instead of a future swallowing it.
                        String fullFailure = "Loot and Recipe Manager integration: " + cause;
                        String detailSuffix = "... [full failure in gametest-results.json]";
                        // Vanilla also places this message in a bounded failure
                        // book. The JSON report above retains the full diagnostic.
                        final String failureMessage = fullFailure.length() <= 800 ? fullFailure
                                : fullFailure.substring(0, 800 - detailSuffix.length()) + detailSuffix;
                        helper.runAfterDelay(1L, () -> {
                            try {
                                helper.fail(failureMessage);
                            } finally {
                                GameTestPacing.endScenario();
                            }
                        });
                    }
                }, server);
        }

        private void baselineAndDiscovery() {
            check(GameTestPacing.enabled(), "asynchronous scenario uses the fixture's explicit 20 TPS wall-clock pacing");
            check(admin.hasPermissions(2) && !admin.hasPermissions(3),
                    "disposable administrator resolves exactly operator level 2 through the real server permission API");
            check(!denied.hasPermissions(1), "ordinary test actor retains operator level 0");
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
            TagKey<Item> relicPool = TagKey.create(Registries.ITEM, ResourceLocation.parse(id("relic_pool")));
            check(new ItemStack(ManagerTestMod.RELIC.get()).is(relicPool),
                    "resolved fixture tag contains the modded relic despite an optional missing member");
            check(new ItemStack(Items.DIAMOND).is(relicPool),
                    "resolved fixture tag contains the related diamond");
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
            // A space cannot occur in a registry ID, so this exercises the
            // server's resolved display-name search instead of its ID fallback.
            JsonObject displayNameSearch = service.request(admin,
                    request("search", "query", "Stone Bricks"));
            success(displayNameSearch, "operator searches a display name containing a space");
            int targetPage = followSearchPagesToItem(displayNameSearch, "Stone Bricks", "minecraft:stone_bricks");
            check(targetPage > 0,
                    "spaced display-name search follows the server's next-page navigation to the exact target item");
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
            // comparisons. Spread adjacent indices over 64-bit seeds: sequential
            // small seeds can correlate the first choice of a single-roll table.
            // This is not an estimator of exact table probability.
            for (long index = 1; index <= 128; index++) total += count(id, item, sampleSeed(index));
            return total;
        }

        private static long sampleSeed(long index) {
            long mixed = index + 0x9e3779b97f4a7c15L;
            mixed = (mixed ^ (mixed >>> 30)) * 0xbf58476d1ce4e5b9L;
            mixed = (mixed ^ (mixed >>> 27)) * 0x94d049bb133111ebL;
            return mixed ^ (mixed >>> 31);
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
            check(!isError(result), message, result);
        }

        private int followSearchPagesToItem(JsonObject firstPage, String query, String targetItem) {
            JsonObject page = firstPage;
            for (int pageIndex = 0; pageIndex < 16; pageIndex++) {
                for (JsonElement element : page.getAsJsonArray("rows")) {
                    JsonObject row = element.getAsJsonObject();
                    if (row.has("request") && row.get("request").isJsonObject()) {
                        JsonObject rowRequest = row.getAsJsonObject("request");
                        if (rowRequest.has("item") && targetItem.equals(rowRequest.get("item").getAsString())) {
                            check(true, "display-name query locates the exact Stone Bricks item through its returned source request");
                            return pageIndex;
                        }
                    }
                }
                JsonObject next = null;
                for (JsonElement element : page.getAsJsonArray("actions")) {
                    JsonObject action = element.getAsJsonObject();
                    if (action.has("label") && "Next page".equals(action.get("label").getAsString())) {
                        check(action.has("enabled") && action.get("enabled").getAsBoolean(),
                                "display-name search next-page action is enabled");
                        check(action.has("request") && action.get("request").isJsonObject(),
                                "display-name search supplies an actual next-page request");
                        next = action.getAsJsonObject("request").deepCopy();
                        break;
                    }
                }
                check(next != null, "exact display-name item remains reachable through the server's paged search");
                check(next.has("action") && "search".equals(next.get("action").getAsString())
                                && next.has("query") && query.equals(next.get("query").getAsString())
                                && next.has("page") && next.get("page").getAsInt() == pageIndex + 1,
                        "next-page request preserves the spaced query and advances one page");
                page = service.request(admin, next);
                success(page, "server accepts its returned display-name pagination request");
            }
            check(false, "display-name target was not found within the bounded 16-page traversal");
            return -1;
        }

        private void error(JsonObject result, String message) {
            check(isError(result), message, result);
        }

        private boolean isError(JsonObject result) {
            return result.has("error") || (result.has("status") &&
                    "error".equalsIgnoreCase(result.get("status").getAsString()));
        }

        private void contains(JsonObject result, String text, String message) {
            check(result.toString().contains(text), message, result);
        }

        private void containsAny(JsonObject result, List<String> words, String message) {
            String encoded = result.toString().toLowerCase(java.util.Locale.ROOT);
            check(words.stream().anyMatch(encoded::contains), message, result);
        }

        private void check(boolean condition, String message) {
            helper.assertTrue(condition, message);
            passedChecks.add(message);
        }

        private void check(boolean condition, String message, JsonObject detail) {
            helper.assertTrue(condition, condition ? message : message + ": " + detail);
            passedChecks.add(message);
        }

        private void writeResult(Throwable failure) throws IOException {
            JsonObject result = new JsonObject();
            result.addProperty("schemaVersion", 1);
            result.addProperty("status", failure == null ? "passed" : "failed");
            result.addProperty("scenario", "actualLootRecipesPermissionsAndRollback");
            result.addProperty("executedScenarios", 1);
            result.addProperty("passedScenarios", failure == null ? 1 : 0);
            result.addProperty("failedScenarios", failure == null ? 0 : 1);
            result.addProperty("assertionsPassed", passedChecks.size());
            result.addProperty("runtimeKind", System.getProperty("loot_recipe_manager.runtimeKind", "unspecified"));
            JsonObject timing = new JsonObject();
            timing.addProperty("pacingEnabled", GameTestPacing.enabled());
            timing.addProperty("pacingScope", "Scenario only; world preparation and post-scenario shutdown retain vanilla unthrottled task draining");
            timing.addProperty("method", "Fixture-only waitUntilNextTick RETURN mixin; preserve vanilla task drain and cap tick completions at 20 TPS using System.nanoTime and parkNanos");
            timing.addProperty("tickPeriodNanos", GameTestPacing.TICK_PERIOD_NANOS);
            timing.addProperty("nominalTimeoutTicks", 2400);
            timing.addProperty("nominalTimeoutSecondsAt20Tps", 120);
            timing.addProperty("scenarioElapsedWallMillis", (System.nanoTime() - startedNanos) / 1_000_000L);
            timing.addProperty("pacedWaitCallsDuringScenario", GameTestPacing.waitCalls() - initialPacedWaitCalls);
            timing.addProperty("pacedWaitMillisDuringScenario", (GameTestPacing.totalWaitNanos() - initialWaitNanos) / 1_000_000L);
            result.add("timing", timing);
            JsonArray stages = new JsonArray();
            completedStages.forEach(stages::add);
            result.add("completedStages", stages);
            JsonArray checks = new JsonArray();
            passedChecks.forEach(checks::add);
            result.add("passedChecks", checks);
            JsonObject sampling = new JsonObject();
            sampling.addProperty("method", "Actual getRandomItems(params, seed), including existing global loot modifiers");
            sampling.addProperty("firstSampleIndex", 1);
            sampling.addProperty("lastSampleIndex", 128);
            sampling.addProperty("seedMethod", "SplitMix64: z=index+0x9e3779b97f4a7c15; z=(z^(z>>>30))*0xbf58476d1ce4e5b9; z=(z^(z>>>27))*0x94d049bb133111eb; seed=z^(z>>>31), with Java long overflow");
            sampling.addProperty("rollsPerSelectedTable", 3);
            sampling.addProperty("purpose", "Deterministic behavior comparison; not an estimate of exact probability");
            result.add("lootSampling", sampling);
            JsonArray limitations = new JsonArray();
            limitations.add("Disposable fixture mod, not the complete live Unyielding installation");
            limitations.add("FakePlayer authorization and fresh views, not a real network reconnect");
            limitations.add("Rendered client and packaged archive identity are reported separately");
            result.add("limitations", limitations);
            if (failure != null) result.addProperty("failure", failure.toString());

            Files.createDirectories(resultFile.getParent());
            Path temporary = resultFile.resolveSibling(".gametest-results-" + UUID.randomUUID() + ".tmp");
            try {
                Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(result) + "\n",
                        StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                Files.move(temporary, resultFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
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
