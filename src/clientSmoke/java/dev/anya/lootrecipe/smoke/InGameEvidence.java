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
import dev.anya.lootrecipe.net.ManagerNetwork;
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
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.glfw.GLFW;

/**
 * Hosted-only native screenshots in a fresh disposable integrated world.
 * Views come from the real ManagerService on its server thread and are rendered
 * unchanged except for the UI's open flag in the original direct-bridge scenes.
 * Explicitly labelled additional scenes use the real client request/response
 * payloads, disconnect fully and reopen this run's own disposable saved world.
 * This remains a separate visual integration scenario, never screenshot proof
 * of the headless GameTest process or a remote multiplayer test.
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
    private static final JsonObject RECONNECT = new JsonObject();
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
    private static JsonObject queuedPacket;
    private static JsonObject packetPreviousView;
    private static String expectedPacketMode;
    private static int packetDeadline;
    private static long lastPacketAt;
    private static int clientRequestPackets;
    private static int clientRequestResponses;
    private static int clientOpenCommands;
    private static int clientOpenResponses;
    private static IntegratedServer priorServer;
    private static ClientPacketListener priorConnection;
    private static Object priorClientPlayer;
    private static UUID reconnectOwner;
    private static List<Rule> reconnectRules = List.of();
    private static ListTag reconnectInventory;
    private static boolean disconnectReturned;
    private static boolean disconnectObserved;
    private static boolean reconnectVerified;
    private static long bootStartedAt;
    private static boolean nativeAccessibilityOnboardingCompleted;
    private static Phase phase = Phase.BOOT;

    private enum Phase {
        BOOT, WORLD, PREPARE, BEGIN, RESPONSE, MUTATION, RESIZE, RENDER, CAPTURE,
        PACKET_SEND, PACKET_RESPONSE, RECONNECT_PREPARE, DISCONNECT, REJOIN,
        REJOIN_VERIFY, OPEN_RESPONSE, FINISH, DONE
    }
    private enum Work {
        WORLD, SEARCH, SOURCES, POOL, WEIGHT_PREVIEW, REUSE_PREVIEW, APPLY_WEIGHT,
        DISABLE_PREVIEW, APPLY_DISABLE, RECIPE_PREVIEW, APPLY_RECIPE,
        PACKET_SEARCH, RECONNECT_SOURCE, RECONNECT_RECIPE,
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
        scene("11a-client-packet-search", "Actual client request and server response payloads search for the modded relic", Work.PACKET_SEARCH),
        scene("11b-reconnect-source-disabled", "Actual client payload view after gracefully disconnecting and reopening this run's own world; selected source remains disabled", Work.RECONNECT_SOURCE),
        scene("11c-reconnect-recipe-disabled", "Actual client payload view after reconnect; the recipe remains absent on both the server and synchronized client", Work.RECONNECT_RECIPE),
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
            if (asynchronousFailure != null) throw new IllegalStateException("Asynchronous evidence operation failed", asynchronousFailure);
            switch (phase) {
                case BOOT -> {
                    if (bootStartedAt == 0) bootStartedAt = System.nanoTime();
                    require(System.nanoTime() - bootStartedAt < 120_000_000_000L,
                            "Initial client setup exceeded two minutes; screen="
                                    + (client.screen == null ? "null" : client.screen.getClass().getName())
                                    + "; overlay=" + (client.getOverlay() == null ? "null" : client.getOverlay().getClass().getName()));
                    if (client.getOverlay() != null) return;
                    if (client.screen instanceof AccessibilityOnboardingScreen onboarding) {
                        // The native Continue button invokes this exact method:
                        // persist onboarding completion, then run the next-screen callback.
                        // Do not dismiss or replace any other first-launch dialog.
                        onboarding.onClose();
                        nativeAccessibilityOnboardingCompleted = true;
                        return;
                    }
                    if (!(client.screen instanceof TitleScreen title)) return;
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
                case PACKET_SEND -> sendQueuedPacket(client);
                case PACKET_RESPONSE -> pollPacketResponse(client);
                case RECONNECT_PREPARE -> disconnectForRejoin(client);
                case DISCONNECT -> reopenOwnWorld(client);
                case REJOIN -> awaitRejoinedOwner(client);
                case REJOIN_VERIFY -> {
                    if (!pending.isDone()) return;
                    requireSuccess(pending.join()); pending = null;
                    require(client.getConnection().getRecipeManager().byKey(ResourceLocation.parse(ITEM)).isEmpty(),
                            "Rejoined client recipe manager still contains the disabled recipe");
                    reconnectVerified = true;
                    RECONNECT.addProperty("clientRecipeSyncVerified", true);
                    RECONNECT.addProperty("completed", true);
                    // Use the ordinary client command to receive the editor's open flag.
                    // No synthetic view is injected during the packet/reconnect scenes.
                    phase = Phase.OPEN_RESPONSE; packetDeadline = tick + 400;
                    client.getConnection().sendCommand("lootmanager");
                    clientOpenCommands++; lastPacketAt = System.nanoTime();
                }
                case OPEN_RESPONSE -> {
                    require(tick <= packetDeadline, "Real /lootmanager command did not open the editor after reconnect");
                    if (!(client.screen instanceof ManagerScreen manager)) return;
                    JsonObject response = actualView(manager); requireSuccess(response);
                    if (!"search".equals(JsonViews.str(response, "mode", ""))) return;
                    clientOpenResponses++;
                    queuePacket(JsonViews.request("entry", "source", TABLE, "path", ENTRY), "entry");
                }
                case RESIZE -> {
                    Scene scene = SCENES.get(sceneIndex);
                    if (client.getWindow().getGuiScaledWidth() != scene.width || client.getWindow().getGuiScaledHeight() != scene.height) return;
                    if (tick - resizeAt < 10 || client.getOverlay() != null) return;
                    if (scene.work == Work.WORLD) client.setScreen(null);
                    else if (!packetScene(scene.work)) {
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
                    require(reconnectVerified && disconnectObserved, "The actual disconnect/rejoin scenario did not complete");
                    require(clientRequestPackets == 3 && clientRequestResponses == 3 && clientOpenResponses == 1,
                            "Actual client packet requests/responses were not all observed");
                    require(client.getConnection().getRecipeManager().byKey(ResourceLocation.parse(ITEM)).isPresent(),
                            "Rollback was not synchronized to the real client recipe manager");
                    RECONNECT.addProperty("rollbackClientRecipeSyncVerified", true);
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
        if (scene.work == Work.PACKET_SEARCH) {
            queuePacket(JsonViews.request("search", "query", "relic"), "search"); return;
        }
        if (scene.work == Work.RECONNECT_SOURCE) {
            require(!disconnectObserved && !reconnectVerified, "Reconnect must run exactly once");
            priorServer = client.getSingleplayerServer(); priorConnection = client.getConnection();
            priorClientPlayer = client.player; reconnectOwner = client.player.getUUID();
            require(priorServer != null && priorConnection != null, "Reconnect needs the actual connected owner");
            pending = serverCall(actor -> {
                var service = ManagerService.get();
                require(!service.busy(), "Cannot disconnect during an editor transaction");
                require(actor.server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().equals(ownWorld(client)),
                        "Refusing to reconnect a world other than this run's own disposable world");
                require(actor.server.getRecipeManager().byKey(ResourceLocation.parse(ITEM)).isEmpty(),
                        "Recipe must be disabled before disconnect");
                reconnectRules = List.copyOf(service.rules());
                require(reconnectRules.stream().anyMatch(r -> r.domain().equals("loot_table") && r.source().equals(TABLE)
                        && r.path().equals(ENTRY) && r.action().equals("disable")), "Source must be disabled before disconnect");
                reconnectInventory = actor.getInventory().save(new ListTag());
                require(reconnectInventory.equals(initialInventory), "Inventory changed before reconnect");
                RECONNECT.addProperty("worldDirectory", WORLD);
                RECONNECT.addProperty("rulesBeforeDisconnect", reconnectRules.size());
                RECONNECT.addProperty("sameClientProcess", true);
                RECONNECT.addProperty("remoteMultiplayerConnection", false);
                return new JsonObject();
            });
            phase = Phase.RECONNECT_PREPARE; return;
        }
        if (scene.work == Work.RECONNECT_RECIPE) {
            require(reconnectVerified, "Recipe reconnect screenshot requires a verified rejoin");
            queuePacket(JsonViews.request("recipe", "source", ITEM), "recipe"); return;
        }
        if (isMutation(scene.work)) {
            require(preview != null && preview.has("previewToken"), "Cannot apply without a real server preview");
            JsonObject apply = JsonViews.request("apply", "token", preview.get("previewToken").getAsString());
            apply.add("version", preview.get("version").deepCopy());
            pending = serverCall(actor -> ManagerService.get().request(actor, apply));
            mutationAccepted = false; phase = Phase.MUTATION; return;
        }
        pending = serverCall(actor -> query(actor, scene.work)); phase = Phase.RESPONSE;
    }

    private static Path ownWorld(Minecraft client) {
        return client.gameDirectory.toPath().resolve("saves").resolve(WORLD).toAbsolutePath().normalize();
    }

    private static void queuePacket(JsonObject request, String mode) {
        queuedPacket = request.deepCopy(); expectedPacketMode = mode;
        phase = Phase.PACKET_SEND;
    }

    private static void sendQueuedPacket(Minecraft client) throws ReflectiveOperationException {
        // Deliberately pace legitimate navigation beyond the server's 100 ms limit.
        if (System.nanoTime() - lastPacketAt < 250_000_000L) return;
        require(client.getConnection() != null && client.screen instanceof ManagerScreen,
                "Actual client connection and open editor are required for the packet test");
        packetPreviousView = actualView((ManagerScreen) client.screen);
        packetDeadline = tick + 400;
        phase = Phase.PACKET_RESPONSE;
        ManagerNetwork.sendRequest(queuedPacket.deepCopy());
        clientRequestPackets++; lastPacketAt = System.nanoTime(); queuedPacket = null;
    }

    private static void pollPacketResponse(Minecraft client) throws ReflectiveOperationException {
        require(tick <= packetDeadline, "No authoritative client response for " + expectedPacketMode);
        require(client.getConnection() != null && client.player != null, "Packet test lost its connection");
        if (!(client.screen instanceof ManagerScreen manager)) return;
        JsonObject response = actualView(manager);
        if (response == packetPreviousView) return;
        requireSuccess(response);
        require(!"rate_limit".equals(JsonViews.str(response, "mode", "")), "Paced packet request was rate limited");
        if (!expectedPacketMode.equals(JsonViews.str(response, "mode", ""))) return;
        clientRequestResponses++;
        acceptResponse(response);
        // Keep the actual payload-delivered view in the screen. Resizing must not
        // replace it with a directly injected copy before its evidence capture.
        beginResize(client);
    }

    private static void disconnectForRejoin(Minecraft client) {
        if (!pending.isDone()) return;
        requireSuccess(pending.join()); pending = null;
        require(client.level != null && client.getSingleplayerServer() == priorServer,
                "Disposable world changed before its controlled disconnect");
        phase = Phase.DISCONNECT; disconnectReturned = false;
        // These are the normal 1.21.1 client teardown APIs. The server is saved
        // and stopped through Minecraft, never killed or reconstructed as a fake player.
        client.level.disconnect();
        client.disconnect(new TitleScreen());
        disconnectReturned = true;
    }

    private static void reopenOwnWorld(Minecraft client) {
        // disconnect() can pump client ticks while waiting for the server. Do not
        // reopen from a reentrant tick until the teardown call has fully returned.
        if (!disconnectReturned) return;
        if (client.player != null || client.level != null || client.getConnection() != null
                || client.getSingleplayerServer() != null || !priorServer.isStopped()) return;
        require(Files.isRegularFile(ownWorld(client).resolve("level.dat")), "Fresh world was not saved before reopen");
        disconnectObserved = true;
        RECONNECT.addProperty("fullDisconnectObserved", true);
        RECONNECT.addProperty("priorIntegratedServerStopped", true);
        phase = Phase.REJOIN;
        client.createWorldOpenFlows().openWorld(WORLD, () ->
                asynchronousFailure = new IllegalStateException("Reopening the disposable evidence world was cancelled or failed"));
    }

    private static void awaitRejoinedOwner(Minecraft client) {
        if (client.player == null && client.screen != null) {
            for (var child : List.copyOf(client.screen.children())) if (child instanceof Button button
                    && (button.getMessage().getString().equals("Proceed")
                    || button.getMessage().getString().equals("I know what I'm doing!"))) {
                button.onPress(); break;
            }
        }
        if (client.player == null || client.level == null || client.getSingleplayerServer() == null
                || client.getConnection() == null || client.getOverlay() != null || client.player.tickCount < 40) return;
        require(client.getSingleplayerServer() != priorServer, "Rejoin reused the prior integrated server instance");
        require(client.getConnection() != priorConnection, "Rejoin reused the prior client connection");
        require(client.player != priorClientPlayer && client.player.getUUID().equals(reconnectOwner),
                "Rejoin did not create a fresh connected player for the same owner");
        client.setScreen(null);
        pending = serverCall(actor -> {
            var service = ManagerService.get();
            require(!service.busy() && actor.server != priorServer, "Fresh integrated server is not ready");
            require(actor.server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().equals(ownWorld(client)),
                    "Rejoin opened a different world");
            require(service.rules().equals(reconnectRules), "Manager rule snapshot changed across disconnect/rejoin");
            require(actor.getUUID().equals(reconnectOwner), "Server rejoin resolved a different owner");
            require(actor.getInventory().save(new ListTag()).equals(reconnectInventory), "Reconnect changed owner inventory");
            require(actor.server.getRecipeManager().byKey(ResourceLocation.parse(ITEM)).isEmpty(),
                    "Disabled recipe returned after disconnect/rejoin");
            var relic = BuiltInRegistries.ITEM.get(ResourceLocation.parse(ITEM));
            var params = new LootParams.Builder(actor.serverLevel())
                    .withParameter(LootContextParams.ORIGIN, actor.position()).create(LootContextParamSets.CHEST);
            var selected = actor.server.reloadableRegistries().getLootTable(
                    ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.parse(TABLE)));
            int selectedRelics = 0;
            for (long seed = 1; seed <= 128; seed++) selectedRelics += selected.getRandomItems(params, seed).stream()
                    .filter(stack -> stack.is(relic)).mapToInt(stack -> stack.getCount()).sum();
            require(selectedRelics == 0, "Actual selected loot source generated the disabled relic after reconnect");
            var unrelated = actor.server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,
                    ResourceLocation.parse("loot_recipe_manager_test:unrelated")));
            int unrelatedRelics = unrelated.getRandomItems(params, 5).stream()
                    .filter(stack -> stack.is(relic)).mapToInt(stack -> stack.getCount()).sum();
            require(unrelatedRelics == 1, "Unrelated source lost the same item after reconnect");
            require(actor.getInventory().save(new ListTag()).equals(reconnectInventory), "Loot checks changed owner inventory");
            RECONNECT.addProperty("newIntegratedServerInstance", true);
            RECONNECT.addProperty("newClientConnectionAndPlayer", true);
            RECONNECT.addProperty("sameWorldAndOwnerVerified", true);
            RECONNECT.addProperty("ruleSnapshotPreserved", true);
            RECONNECT.addProperty("inventoryPreserved", true);
            RECONNECT.addProperty("serverRecipeAbsent", true);
            RECONNECT.addProperty("selectedRelicCountAcrossSeeds1to128", selectedRelics);
            RECONNECT.addProperty("unrelatedRelicCountAtSeed5", unrelatedRelics);
            RECONNECT.addProperty("lootCheckMethod", "Actual getRandomItems(params, seed) after rejoin; deterministic behavior check, not a probability estimate; no items granted");
            return new JsonObject();
        });
        phase = Phase.REJOIN_VERIFY;
    }

    private static boolean packetScene(Work work) {
        return work == Work.PACKET_SEARCH || work == Work.RECONNECT_SOURCE || work == Work.RECONNECT_RECIPE;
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
        if (scene.work == Work.SEARCH || scene.work == Work.SOURCES || scene.work == Work.PACKET_SEARCH)
            require(text.contains(ITEM), "Real server response lost the requested item");
        if (scene.work == Work.POOL) require(text.contains(ITEM) && text.contains("minecraft:diamond"), "Related pool entries are missing");
        if (scene.work == Work.CONDITIONAL) require(text.contains("conditional") || text.contains("unknown"), "Conditional odds are not labelled");
        if (scene.work == Work.READ_ONLY) require(text.contains("read-only") && !response.has("weightInput"), "Dynamic source is not read-only");
        if (scene.work == Work.RECONNECT_SOURCE)
            require(text.contains(TABLE) && text.contains("disabled by manager"), "Actual reconnect payload did not show the disabled source");
        if (scene.work == Work.RECONNECT_RECIPE)
            require(text.contains(ITEM) && text.contains("loaded recipe: false") && text.contains("disabled by manager"),
                    "Actual reconnect payload did not show the disabled recipe");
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
                JsonObject expected = displayed.deepCopy();
                if (!packetScene(scene.work)) expected.addProperty("open", true);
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
                : packetScene(scene.work) ? "native_in_world_authoritative_editor_view_actual_client_request_response_payloads"
                : "native_in_world_authoritative_editor_view_direct_server_bridge");
        record.addProperty("actualClientRequestResponse", packetScene(scene.work));
        record.addProperty("afterVerifiedDisconnectRejoin", reconnectVerified);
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
        result.addProperty("runtimeLoading", "packaged_archive_launch_requested; see runtime-identity.json for verified loaded JAR paths and SHA-256");
        result.addProperty("requestTransport", "Original scenes use direct server-thread test bridge; explicitly labelled packet/reconnect scenes use actual client request and response payloads without injected views");
        result.addProperty("clientRequestPacketsSentByDriver", clientRequestPackets);
        result.addProperty("clientRequestResponsesObservedByDriver", clientRequestResponses);
        result.addProperty("clientOpenCommandsSentByDriver", clientOpenCommands);
        result.addProperty("clientOpenResponsesObservedByDriver", clientOpenResponses);
        result.add("disconnectRejoin", RECONNECT.deepCopy());
        result.addProperty("headlessGameTestScreenshotProof", false);
        result.addProperty("importedWorldOrPlayerData", false);
        result.addProperty("nativeAccessibilityOnboardingCompleted", nativeAccessibilityOnboardingCompleted);
        return result;
    }

    private static void writeResult(Minecraft client, boolean passed, Throwable failure) throws IOException {
        JsonObject result = provenance(); result.addProperty("passed", passed); result.addProperty("worldOpened", client.level != null || !CAPTURES.isEmpty());
        result.addProperty("scope", "Separate real integrated-world visual scenario, including actual client packets and graceful disconnect/rejoin of this run's own world in the same client process; not headless GameTest screenshots, a fresh-client-process persistence test, or a remote multiplayer handshake test");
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
