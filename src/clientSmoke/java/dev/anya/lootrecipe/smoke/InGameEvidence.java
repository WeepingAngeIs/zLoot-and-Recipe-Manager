package dev.anya.lootrecipe.smoke;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.anya.lootrecipe.JsonViews;
import dev.anya.lootrecipe.ManagerService;
import dev.anya.lootrecipe.client.ClientScreens;
import dev.anya.lootrecipe.client.ManagerScreen;
import dev.anya.lootrecipe.core.Rule;
import dev.anya.lootrecipe.core.RuleEngine;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Hosted-only native screenshots in a fresh disposable integrated world.
 * Views come from the real ManagerService on its server thread and are rendered
 * unchanged except for the UI's open flag. The driver uses a direct test bridge,
 * not client request packets or automated mouse clicks. This is a separate visual
 * integration scenario, never screenshot proof of the headless GameTest process.
 */
@EventBusSubscriber(modid = ClientSmokeMod.ID, value = Dist.CLIENT)
public final class InGameEvidence {
    private static final boolean ENABLED = Boolean.getBoolean("loot_recipe_manager.inGameEvidence");
    private static final String WORLD = "LootManagerHostedEvidence";
    private static final String ITEM = "loot_recipe_manager_test:relic";
    private static final String TABLE = "loot_recipe_manager_test:selected";
    private static final String ENTRY = "pools/0/entries/0";
    private static final long STARTED = System.nanoTime();
    private static final AtomicBoolean CAPTURE_DONE = new AtomicBoolean();
    private static final JsonArray CAPTURES = new JsonArray();
    private static volatile Throwable asynchronousFailure;
    private static List<Rule> initialRules = List.of();
    private static ListTag initialInventory;
    private static String originalBackup;
    private static JsonObject preview;
    private static JsonObject displayed;
    private static CompletableFuture<JsonObject> pending;
    private static boolean mutationAccepted;
    private static int sceneIndex;
    private static int tick;
    private static int resizeAt;
    private static int pollAt;
    private static int renderedFrames;
    private static Phase phase = Phase.BOOT;

    private enum Phase { BOOT, WORLD, PREPARE, BEGIN, RESPONSE, MUTATION, RESIZE, RENDER, CAPTURE, FINISH, DONE }
    private enum Work {
        WORLD, SEARCH, SOURCES, POOL, WEIGHT_PREVIEW, REUSE_PREVIEW, APPLY_WEIGHT,
        DISABLE_PREVIEW, APPLY_DISABLE, RECIPE_PREVIEW, APPLY_RECIPE,
        CONDITIONAL, READ_ONLY, ROLLBACK_PREVIEW, APPLY_ROLLBACK, RESTORED_RECIPE
    }
    private record Scene(String id, String description, Work work, int width, int height, boolean bottom) {}
    private static final List<Scene> SCENES = List.of(
        scene("01-disposable-world", "Generated hosted world and real integrated player; no imported world or player data", Work.WORLD),
        scene("02-item-search", "Actual server item-name search for the fixture relic", Work.SEARCH),
        scene("03-item-sources", "Actual recipe and loot source discovery for the registered modded item", Work.SOURCES),
        scene("04-related-pool", "Actual selected pool with the relic and related diamond entry", Work.POOL),
        new Scene("05-weight-preview-compact", "Actual weight 3 to 1 preview at compact GUI scale", Work.WEIGHT_PREVIEW, 320, 240, false),
        new Scene("06-weight-preview-actions", "Same actual preview scrolled to its final reviewed actions", Work.REUSE_PREVIEW, 320, 240, true),
        scene("07-weight-applied", "Actual server state after the previewed relative-weight edit completed", Work.APPLY_WEIGHT),
        scene("08-disable-preview", "Actual exact-source disable preview with before and after scope", Work.DISABLE_PREVIEW),
        scene("09-source-disabled", "Actual selected entry disabled after verified server reload", Work.APPLY_DISABLE),
        scene("10-recipe-preview", "Actual recipe-disable preview preserving original source identity", Work.RECIPE_PREVIEW),
        scene("11-recipe-disabled", "Actual recipe manager no longer contains the selected recipe", Work.APPLY_RECIPE),
        scene("12-conditional-source", "Actual conditional source with conditional or unknown odds labels", Work.CONDITIONAL),
        scene("13-readonly-source", "Actual dynamic source and its unsupported/read-only explanation", Work.READ_ONLY),
        new Scene("14-readonly-controls", "Actual dynamic source scrolled to disabled edit controls", Work.READ_ONLY, 640, 360, true),
        scene("15-rollback-preview", "Actual backup rollback preview of the complete original manager rules", Work.ROLLBACK_PREVIEW),
        scene("16-rollback-restored", "Actual selected source restored after rollback and verified reload", Work.APPLY_ROLLBACK),
        scene("17-recipe-restored", "Actual recipe availability restored with the original rule snapshot", Work.RESTORED_RECIPE)
    );

    private InGameEvidence() {}
    private static Scene scene(String id, String description, Work work) { return new Scene(id, description, work, 640, 360, false); }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ENABLED || phase == Phase.DONE) return;
        Minecraft client = Minecraft.getInstance();
        try {
            tick++;
            require("true".equalsIgnoreCase(System.getenv("GITHUB_ACTIONS")), "In-game evidence is restricted to the hosted workflow");
            require(System.nanoTime() - STARTED < 600_000_000_000L, "In-game evidence exceeded ten minutes");
            if (asynchronousFailure != null) throw new IllegalStateException("Screenshot write failed", asynchronousFailure);
            switch (phase) {
                case BOOT -> {
                    if (!(client.screen instanceof TitleScreen title) || client.getOverlay() != null) return;
                    require(client.level == null && client.getConnection() == null, "Evidence must start without an existing world or connection");
                    Path world = client.gameDirectory.toPath().resolve("saves").resolve(WORLD);
                    require(!Files.exists(world), "Refusing to reuse an existing world: " + WORLD);
                    phase = Phase.WORLD;
                    client.createWorldOpenFlows().createFreshLevel(WORLD,
                        new LevelSettings("Loot Manager hosted evidence", GameType.CREATIVE, false, Difficulty.PEACEFUL,
                            true, new GameRules(), WorldDataConfiguration.DEFAULT),
                        new WorldOptions(20261130L, false, false), WorldPresets::createNormalWorldDimensions, title);
                }
                case WORLD -> {
                    // Only acknowledge the known vanilla experimental-world prompt in this new CI world.
                    if (client.player == null && client.screen != null) {
                        for (var child : List.copyOf(client.screen.children())) if (child instanceof Button button
                                && (button.getMessage().getString().equals("Proceed")
                                || button.getMessage().getString().equals("I know what I'm doing!"))) {
                            button.onPress(); break;
                        }
                    }
                    if (client.player == null || client.level == null || client.getSingleplayerServer() == null
                            || client.getConnection() == null || client.getOverlay() != null || client.player.tickCount < 40) return;
                    require(BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(ITEM)), "Hosted fixture mod/item is not loaded");
                    client.setScreen(null);
                    client.options.hideGui = false;
                    client.options.renderDistance().set(2);
                    client.options.bobView().set(false);
                    pending = serverCall(actor -> {
                        var service = ManagerService.get();
                        require(actor.hasPermissions(2), "Generated integrated-world owner lacks editor permission");
                        require(service.rules().isEmpty(), "Visual run must start with no existing manager overrides");
                        initialRules = List.copyOf(service.rules());
                        initialInventory = actor.getInventory().save(new ListTag());
                        var level = actor.serverLevel();
                        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, actor.server);
                        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, actor.server);
                        level.setDayTime(6000);
                        level.setWeatherParameters(6000, 0, false, false);
                        BlockPos floor = actor.blockPosition().above(4);
                        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) {
                            level.setBlockAndUpdate(floor.offset(x, 0, z), Blocks.SMOOTH_STONE.defaultBlockState());
                            for (int y = 1; y <= 4; y++) level.setBlockAndUpdate(floor.offset(x, y, z), Blocks.AIR.defaultBlockState());
                        }
                        actor.setYRot(180); actor.setXRot(10);
                        actor.teleportTo(floor.getX() + 0.5, floor.getY() + 1.0, floor.getZ() + 0.5);
                        return service.request(actor, JsonViews.request("search", "query", "relic"));
                    });
                    phase = Phase.PREPARE;
                }
                case PREPARE -> {
                    if (!pending.isDone()) return;
                    requireSuccess(pending.join()); pending = null; phase = Phase.BEGIN;
                }
                case BEGIN -> begin(client);
                case RESPONSE -> {
                    if (!pending.isDone()) return;
                    JsonObject response = pending.join(); pending = null;
                    acceptResponse(response); beginResize(client);
                }
                case MUTATION -> pollMutation(client);
                case RESIZE -> {
                    Scene scene = SCENES.get(sceneIndex);
                    if (client.getWindow().getGuiScaledWidth() != scene.width || client.getWindow().getGuiScaledHeight() != scene.height) return;
                    if (tick - resizeAt < 10 || client.getOverlay() != null) return;
                    if (scene.work == Work.WORLD) client.setScreen(null);
                    else {
                        JsonObject envelope = displayed.deepCopy(); envelope.addProperty("open", true);
                        ClientScreens.receive(envelope);
                    }
                    renderedFrames = 0; phase = Phase.RENDER;
                }
                case CAPTURE -> {
                    if (!CAPTURE_DONE.get()) return;
                    recordCapture(client); sceneIndex++; phase = Phase.BEGIN;
                }
                case FINISH -> {
                    if (!pending.isDone()) return;
                    requireSuccess(pending.join()); pending = null;
                    writeResult(client, true, null);
                    System.out.println("LOOT_RECIPE_MANAGER_INGAME_EVIDENCE_PASS captures=" + CAPTURES.size());
                    phase = Phase.DONE;
                    client.stop();
                }
                default -> { }
            }
        } catch (Throwable failure) { fail(client, failure); }
    }

    private static void begin(Minecraft client) {
        if (sceneIndex == SCENES.size()) {
            pending = serverCall(actor -> {
                require(ManagerService.get().rules().equals(initialRules), "Final rule snapshot differs from the original");
                require(actor.getInventory().save(new ListTag()).equals(initialInventory), "Visual editor scenario changed the generated actor inventory");
                require(actor.server.getRecipeManager().byKey(ResourceLocation.parse(ITEM)).isPresent(), "Recipe was not restored");
                return ManagerService.get().request(actor, JsonViews.request("recipe", "source", ITEM));
            });
            phase = Phase.FINISH; return;
        }
        Scene scene = SCENES.get(sceneIndex);
        if (scene.work == Work.WORLD) { displayed = null; beginResize(client); return; }
        if (scene.work == Work.REUSE_PREVIEW) { require(preview != null, "Missing reviewed preview"); displayed = preview.deepCopy(); beginResize(client); return; }
        if (isMutation(scene.work)) {
            require(preview != null && preview.has("previewToken"), "Cannot apply without a real server preview");
            JsonObject apply = JsonViews.request("apply", "token", preview.get("previewToken").getAsString());
            apply.add("version", preview.get("version").deepCopy());
            pending = serverCall(actor -> ManagerService.get().request(actor, apply));
            mutationAccepted = false; phase = Phase.MUTATION; return;
        }
        pending = serverCall(actor -> query(actor, scene.work)); phase = Phase.RESPONSE;
    }

    private static JsonObject query(ServerPlayer actor, Work work) {
        var service = ManagerService.get();
        JsonObject request = switch (work) {
            case SEARCH -> JsonViews.request("search", "query", "relic");
            case SOURCES -> JsonViews.request("sources", "item", ITEM);
            case POOL -> { JsonObject r = JsonViews.request("pool", "source", TABLE); r.addProperty("pool", 0); yield r; }
            case WEIGHT_PREVIEW -> { JsonObject r = edit("loot_table", TABLE, ENTRY, "weight", service.version()); r.addProperty("value", 1); yield r; }
            case DISABLE_PREVIEW -> edit("loot_table", TABLE, ENTRY, "disable", service.version());
            case RECIPE_PREVIEW -> edit("recipe", ITEM, "", "disable", service.version());
            case CONDITIONAL -> JsonViews.request("entry", "source", "loot_recipe_manager_test:conditional", "path", ENTRY);
            case READ_ONLY -> JsonViews.request("entry", "source", "loot_recipe_manager_test:dynamic", "path", ENTRY);
            case ROLLBACK_PREVIEW -> { require(originalBackup != null, "Original backup is missing"); yield JsonViews.request("preview_rollback", "backup", originalBackup); }
            case APPLY_WEIGHT, APPLY_DISABLE, APPLY_ROLLBACK -> JsonViews.request("entry", "source", TABLE, "path", ENTRY);
            case APPLY_RECIPE, RESTORED_RECIPE -> JsonViews.request("recipe", "source", ITEM);
            default -> throw new IllegalStateException("No server query for " + work);
        };
        return service.request(actor, request);
    }

    private static JsonObject edit(String domain, String source, String path, String operation, long version) {
        JsonObject request = JsonViews.request("preview", "domain", domain, "source", source, "path", path, "operation", operation);
        request.addProperty("version", version); return request;
    }

    private static void pollMutation(Minecraft client) {
        if (!mutationAccepted) {
            if (!pending.isDone()) return;
            requireSuccess(pending.join()); pending = null; mutationAccepted = true; pollAt = tick + 10; return;
        }
        Scene scene = SCENES.get(sceneIndex);
        if (pending == null) {
            if (tick < pollAt) return;
            pending = serverCall(actor -> {
                var service = ManagerService.get(); if (service.busy()) return null;
                switch (scene.work) {
                    case APPLY_WEIGHT -> {
                        require(service.rules().stream().anyMatch(r -> r.domain().equals("loot_table") && r.source().equals(TABLE)
                                && r.path().equals(ENTRY) && r.action().equals("weight") && r.weight() == 1), "Weight preview did not commit");
                        originalBackup = service.lastBackup();
                    }
                    case APPLY_DISABLE -> require(service.rules().stream().anyMatch(r -> r.domain().equals("loot_table") && r.source().equals(TABLE)
                            && r.path().equals(ENTRY) && r.action().equals("disable")), "Source disable did not commit");
                    case APPLY_RECIPE -> require(actor.server.getRecipeManager().byKey(ResourceLocation.parse(ITEM)).isEmpty(), "Disabled recipe remains loaded");
                    case APPLY_ROLLBACK -> {
                        require(service.rules().equals(initialRules), "Rollback did not restore the original rules");
                        require(actor.server.getRecipeManager().byKey(ResourceLocation.parse(ITEM)).isPresent(), "Rollback did not restore recipe availability");
                    }
                    default -> throw new IllegalStateException("Unexpected mutation " + scene.work);
                }
                return query(actor, scene.work);
            });
            return;
        }
        if (!pending.isDone()) return;
        JsonObject response = pending.join(); pending = null;
        if (response == null) { pollAt = tick + 5; return; }
        acceptResponse(response); beginResize(client);
    }

    private static boolean isMutation(Work work) {
        return work == Work.APPLY_WEIGHT || work == Work.APPLY_DISABLE || work == Work.APPLY_RECIPE || work == Work.APPLY_ROLLBACK;
    }

    private static void acceptResponse(JsonObject response) {
        requireSuccess(response); displayed = response.deepCopy();
        Scene scene = SCENES.get(sceneIndex);
        String text = response.toString().toLowerCase(Locale.ROOT);
        if (scene.work == Work.SEARCH || scene.work == Work.SOURCES) require(text.contains(ITEM), "Real server response lost the requested item");
        if (scene.work == Work.POOL) require(text.contains(ITEM) && text.contains("minecraft:diamond"), "Related pool entries are missing");
        if (scene.work == Work.CONDITIONAL) require(text.contains("conditional") || text.contains("unknown"), "Conditional odds are not labelled");
        if (scene.work == Work.READ_ONLY) require(text.contains("read-only") && !response.has("weightInput"), "Dynamic source is not read-only");
        if (response.has("previewToken")) preview = response.deepCopy();
    }

    private static void beginResize(Minecraft client) {
        Scene scene = SCENES.get(sceneIndex);
        client.options.guiScale().set(2);
        GLFW.glfwSetWindowSize(client.getWindow().getWindow(), scene.width * 2, scene.height * 2);
        GLFW.glfwSetCursorPos(client.getWindow().getWindow(), 4, 4);
        client.resizeDisplay(); resizeAt = tick; phase = Phase.RESIZE;
    }

    @SubscribeEvent
    public static void render(RenderFrameEvent.Post event) {
        if (!ENABLED || phase != Phase.RENDER) return;
        Minecraft client = Minecraft.getInstance();
        try {
            require(client.player != null && client.level != null && client.getSingleplayerServer() != null,
                    "Native evidence lost its real integrated world");
            if (client.getOverlay() != null) return;
            Scene scene = SCENES.get(sceneIndex);
            if (scene.work != Work.WORLD) {
                require(client.screen instanceof ManagerScreen, "Actual manager screen is missing");
                JsonObject actual = actualView((ManagerScreen) client.screen);
                JsonObject expected = displayed.deepCopy(); expected.addProperty("open", true);
                require(RuleEngine.hash(actual).equals(RuleEngine.hash(expected)), "Displayed view changed before capture");
            } else require(client.screen == null, "World context screenshot has an unexpected overlay");
            renderedFrames++;
            if (renderedFrames == 8 && scene.bottom) {
                require(client.screen.mouseScrolled(scene.width / 2.0, scene.height / 2.0, 0, -10_000), "Could not scroll the real view to final actions");
            }
            if (renderedFrames < 20) return;
            require(client.getWindow().getGuiScaledWidth() == scene.width && client.getWindow().getGuiScaledHeight() == scene.height,
                    "Native GUI size differs from the scenario");
            Path screenshot = client.gameDirectory.toPath().resolve("screenshots").resolve(scene.id + ".png");
            Files.createDirectories(screenshot.getParent());
            require(!Files.exists(screenshot), "Refusing to overwrite an existing original capture");
            CAPTURE_DONE.set(false); phase = Phase.CAPTURE;
            Screenshot.grab(client.gameDirectory, scene.id + ".png", client.getMainRenderTarget(), result -> {
                try {
                    byte[] bytes = Files.readAllBytes(screenshot);
                    require(bytes.length > 8 && bytes[0] == (byte) 137 && bytes[1] == 80 && bytes[2] == 78 && bytes[3] == 71,
                            "Native screenshot did not write a PNG");
                    CAPTURE_DONE.set(true);
                } catch (Throwable failure) { asynchronousFailure = failure; }
            });
        } catch (Throwable failure) { fail(client, failure); }
    }

    private static void recordCapture(Minecraft client) throws Exception {
        Scene scene = SCENES.get(sceneIndex); Path image = client.gameDirectory.toPath().resolve("screenshots").resolve(scene.id + ".png");
        JsonObject record = new JsonObject(); record.addProperty("scenarioId", scene.id); record.addProperty("description", scene.description);
        record.addProperty("screenshot", scene.id + ".png");
        record.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(image))));
        record.addProperty("worldOpened", true);
        record.addProperty("scope", scene.work == Work.WORLD ? "native_disposable_world_context_no_editor_view"
                : "native_in_world_authoritative_editor_view_direct_server_bridge");
        record.addProperty("stage", scene.work.name()); record.addProperty("guiWidth", scene.width); record.addProperty("guiHeight", scene.height); record.addProperty("scrolledToBottom", scene.bottom);
        if (displayed != null) { record.addProperty("serverViewMode", displayed.get("mode").getAsString()); record.add("serverRevision", displayed.get("version").deepCopy()); record.addProperty("serverViewCanonicalSha256", RuleEngine.hash(displayed)); }
        CAPTURES.add(record);
        JsonObject index = provenance(); index.addProperty("worldOpened", true); index.add("scenarios", CAPTURES.deepCopy());
        Files.writeString(client.gameDirectory.toPath().resolve("capture-index.json"), new GsonBuilder().setPrettyPrinting().create().toJson(index));
        writeResult(client, false, null);
    }

    private static JsonObject provenance() {
        JsonObject result = new JsonObject();
        JsonArray planned = new JsonArray(); SCENES.forEach(scene -> planned.add(scene.id)); result.add("plannedScenarios", planned);
        result.addProperty("sourceCommit", System.getenv("GITHUB_SHA"));
        result.addProperty("workflowRun", System.getenv("GITHUB_SERVER_URL") + "/" + System.getenv("GITHUB_REPOSITORY") + "/actions/runs/" + System.getenv("GITHUB_RUN_ID"));
        result.addProperty("runAttempt", System.getenv("GITHUB_RUN_ATTEMPT"));
        result.addProperty("runtimeLoading", "development_classpath_from_tested_commit; candidate_JAR_hash_is_separate");
        result.addProperty("requestTransport", "direct server-thread test bridge; normal server notifications may use clientbound payloads");
        result.addProperty("clientRequestPacketsSentByDriver", 0);
        result.addProperty("headlessGameTestScreenshotProof", false);
        result.addProperty("importedWorldOrPlayerData", false);
        return result;
    }

    private static void writeResult(Minecraft client, boolean passed, Throwable failure) throws IOException {
        JsonObject result = provenance(); result.addProperty("passed", passed); result.addProperty("worldOpened", client.level != null || !CAPTURES.isEmpty());
        result.addProperty("scope", "separate real integrated-world visual scenario; not headless GameTest screenshots or a remote multiplayer handshake test");
        result.addProperty("complete", phase == Phase.FINISH && passed); result.addProperty("expectedCaptures", SCENES.size()); result.addProperty("completedCaptures", CAPTURES.size());
        result.addProperty("phase", phase.name()); result.add("scenarios", CAPTURES.deepCopy());
        if (failure != null) result.addProperty("failure", failure.getClass().getSimpleName() + ": " + String.valueOf(failure.getMessage()));
        Files.createDirectories(client.gameDirectory.toPath());
        Files.writeString(client.gameDirectory.toPath().resolve("ingame-evidence-result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(result));
    }

    private static CompletableFuture<JsonObject> serverCall(Function<ServerPlayer, JsonObject> action) {
        Minecraft client = Minecraft.getInstance(); var server = client.getSingleplayerServer();
        require(server != null && client.player != null, "A real integrated owner is required");
        UUID actorId = client.player.getUUID(); CompletableFuture<JsonObject> future = new CompletableFuture<>();
        server.execute(() -> {
            try { ServerPlayer actor = server.getPlayerList().getPlayer(actorId); require(actor != null, "Integrated owner is not connected"); future.complete(action.apply(actor)); }
            catch (Throwable failure) { future.completeExceptionally(failure); }
        });
        return future;
    }

    private static JsonObject actualView(ManagerScreen screen) throws ReflectiveOperationException {
        Field field = ManagerScreen.class.getDeclaredField("view"); field.setAccessible(true); return (JsonObject) field.get(screen);
    }
    private static void requireSuccess(JsonObject response) {
        require(response != null && !response.has("error") && !"error".equals(JsonViews.str(response, "status", "")), "Server rejected visual scenario: " + response);
    }
    private static void require(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
    private static void fail(Minecraft client, Throwable failure) {
        if (phase == Phase.DONE) return;
        try { writeResult(client, false, failure); } catch (IOException outputFailure) { failure.addSuppressed(outputFailure); }
        System.err.println("LOOT_RECIPE_MANAGER_INGAME_EVIDENCE_FAIL phase=" + phase + " scenario=" + sceneIndex); failure.printStackTrace();
        phase = Phase.DONE; System.exit(1);
    }
}
