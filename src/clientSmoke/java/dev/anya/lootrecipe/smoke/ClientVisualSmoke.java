package dev.anya.lootrecipe.smoke;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.anya.lootrecipe.client.ClientScreens;
import dev.anya.lootrecipe.client.ManagerScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;

/**
 * Fixture rendering only: this process never opens a world or connects to a server.
 * It exercises the actual production screen and GLFW viewport on hosted Xvfb,
 * without invoking any network action. It does not prove multiplayer integration.
 */
@EventBusSubscriber(modid = ClientSmokeMod.ID, value = Dist.CLIENT)
public final class ClientVisualSmoke {
    private static final boolean ENABLED = Boolean.getBoolean("loot_recipe_manager.clientSmoke");
    private static final long STARTED = System.nanoTime();
    private static final AtomicBoolean SCREENSHOT_FINISHED = new AtomicBoolean();
    private static final List<Scenario> SCENARIOS = List.of(
            new Scenario("sources-top-320x240", "sources", 320, 240, false),
            new Scenario("sources-bottom-320x240", "sources", 320, 240, true),
            new Scenario("preview-top-320x240", "preview", 320, 240, false),
            new Scenario("preview-bottom-320x240", "preview", 320, 240, true),
            new Scenario("preview-top-640x360", "preview", 640, 360, false),
            new Scenario("pool-top-640x360", "pool", 640, 360, false),
            new Scenario("readonly-bottom-640x360", "readonly", 640, 360, true));
    private static final JsonArray RESULTS = new JsonArray();
    private static int scenarioIndex;
    private static int stage;
    private static int frames;

    private ClientVisualSmoke() {}

    @SubscribeEvent
    public static void render(RenderFrameEvent.Post event) {
        if (!ENABLED || stage == 99) return;
        Minecraft minecraft = Minecraft.getInstance();
        try {
            require(System.nanoTime() - STARTED < 240_000_000_000L, "Client smoke timed out");
            require(minecraft.level == null && minecraft.player == null && minecraft.getConnection() == null,
                    "Fixture must not open a world or connect to a server");
            Scenario scenario = SCENARIOS.get(scenarioIndex);
            switch (stage) {
                case 0 -> {
                    if (minecraft.getOverlay() != null || minecraft.screen == null) return;
                    minecraft.options.guiScale().set(2);
                    GLFW.glfwSetWindowSize(minecraft.getWindow().getWindow(), scenario.width * 2, scenario.height * 2);
                    GLFW.glfwSetCursorPos(minecraft.getWindow().getWindow(), 4, 4);
                    minecraft.resizeDisplay();
                    advance(1);
                }
                case 1 -> {
                    frames++;
                    if (minecraft.getWindow().getGuiScaledWidth() != scenario.width
                            || minecraft.getWindow().getGuiScaledHeight() != scenario.height) {
                        require(frames < 180, "Viewport did not resize to " + scenario.width + "x" + scenario.height);
                        return;
                    }
                    if (frames < 12) return;
                    ClientScreens.receive(fixture(scenario.kind));
                    advance(2);
                }
                case 2 -> {
                    if (++frames < 12) return;
                    require(minecraft.screen instanceof ManagerScreen, "Fixture editor did not open");
                    checkGeometry(minecraft.screen, scenario);
                    if (scenario.bottom) {
                        int top = integer(minecraft.screen, "bodyTop");
                        boolean handled = minecraft.screen.mouseScrolled(scenario.width / 2.0, top + 12, 0, -10_000);
                        require(handled, "Scrollable fixture body rejected a scroll");
                    }
                    advance(3);
                }
                case 3 -> {
                    if (++frames < 12) return;
                    JsonObject checked = checkGeometry(minecraft.screen, scenario);
                    if (scenario.bottom) {
                        require(decimal(minecraft.screen, "scroll") > 0, "Long fixture body did not scroll");
                        int content = integer(minecraft.screen, "contentHeight");
                        int viewport = integer(minecraft.screen, "bodyBottom") - integer(minecraft.screen, "bodyTop");
                        require(Math.abs(decimal(minecraft.screen, "scroll") - Math.max(0, content - viewport)) < 0.01,
                                "Scroll did not reach the final actions");
                    }
                    checked.addProperty("fixture", scenario.kind);
                    checked.addProperty("scenarioId", scenario.name);
                    checked.addProperty("scope", "synthetic-client-layout-demo-no-world");
                    checked.addProperty("scrollBottom", scenario.bottom);
                    checked.addProperty("screenshot", scenario.name + ".png");
                    RESULTS.add(checked);
                    writeCaptureIndex(minecraft);
                    capture(minecraft, scenario.name + ".png");
                    advance(4);
                }
                case 4 -> {
                    if (!SCREENSHOT_FINISHED.get()) return;
                    Path captured = minecraft.gameDirectory.toPath().resolve("screenshots").resolve(scenario.name + ".png");
                    RESULTS.get(scenarioIndex).getAsJsonObject().addProperty("sha256",
                            HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(captured))));
                    JsonObject contrast = measureTextContrast(captured, scenario,
                            RESULTS.get(scenarioIndex).getAsJsonObject());
                    RESULTS.get(scenarioIndex).getAsJsonObject().add("pixelContrast", contrast);
                    writeCaptureIndex(minecraft);
                    require(contrast.get("passed").getAsBoolean(),
                            "Original screenshot custom text lacks brightness or contrast: " + scenario.name + " " + contrast);
                    scenarioIndex++;
                    if (scenarioIndex < SCENARIOS.size()) advance(0);
                    else finish(minecraft);
                }
                default -> throw new IllegalStateException("Unknown smoke stage " + stage);
            }
        } catch (Throwable failure) {
            System.err.println("LOOT_RECIPE_MANAGER_CLIENT_SMOKE_FAIL stage=" + stage + " scenario=" + scenarioIndex);
            failure.printStackTrace();
            stage = 99;
            System.exit(1);
        }
    }

    private static void writeCaptureIndex(Minecraft minecraft) throws IOException {
        JsonObject captureIndex = new JsonObject();
        captureIndex.addProperty("fixtureOnly", true);
        captureIndex.addProperty("worldOpened", false);
        captureIndex.add("plannedScenarios", plannedScenarios());
        captureIndex.add("scenarios", RESULTS.deepCopy());
        Files.writeString(minecraft.gameDirectory.toPath().resolve("capture-index.json"), captureIndex.toString());
    }

    private static JsonObject checkGeometry(Screen screen, Scenario scenario) throws ReflectiveOperationException {
        require(screen instanceof ManagerScreen, "Manager screen missing");
        require(screen.width == scenario.width && screen.height == scenario.height, "Incorrect GUI dimensions");
        int top = integer(screen, "bodyTop");
        int bottom = integer(screen, "bodyBottom");
        require(top >= 34 && bottom > top && bottom <= screen.height - 30, "Invalid body bounds");
        if (scenario.kind.equals("preview")) require(screen.getFocused() == null,
                "Async preview inherited focus from the previous view");
        List<Rect> visible = new ArrayList<>();
        int fixedCount = 0;
        int bodyCount = 0;
        boolean weight = false;
        boolean search = false;
        boolean disabledAction = false;
        for (GuiEventListener child : screen.children()) {
            if (!(child instanceof AbstractWidget widget)) continue;
            if (widget instanceof EditBox box) {
                if (box.getMessage().getString().equals("Relative weight")) {
                    weight = true;
                    require(box.getValue().equals("5"), "Weight input did not retain its server value");
                } else search = true;
            }
            if (widget instanceof Button && widget.getMessage().getString().equals("Apply unavailable")) {
                disabledAction = !widget.active;
            }
            if (!widget.visible) continue;
            String label = widget.getMessage().getString();
            boolean fixed = widget instanceof EditBox || label.equals("Close")
                    || label.equals("Search") || label.equals("Preview weight");
            require(widget.getX() >= 0 && widget.getX() + widget.getWidth() <= screen.width && widget.getWidth() > 0,
                    "Widget outside horizontal viewport: " + label);
            int y1 = widget.getY();
            int y2 = y1 + widget.getHeight();
            if (fixed) {
                require(y1 >= 0 && y2 <= screen.height, "Fixed widget outside viewport: " + label);
                fixedCount++;
            } else {
                // Content intentionally extends beyond the viewport and is scissored.
                require(y2 > top && y1 < bottom, "Offscreen body widget was left visible: " + label);
                if (widget instanceof Button && (y1 < top || y2 > bottom)) {
                    require(!widget.active, "Partially clipped action remains active: " + label);
                }
                y1 = Math.max(y1, top);
                y2 = Math.min(y2, bottom);
                bodyCount++;
            }
            Rect current = new Rect(widget.getX(), y1, widget.getX() + widget.getWidth(), y2, label);
            for (Rect prior : visible) {
                require(!current.intersects(prior), "Visible widgets overlap: " + prior.label + " / " + label);
            }
            visible.add(current);
        }
        require(fixedCount >= 1, "Close control missing");
        require(!scenario.kind.equals("sources") || search, "Search input missing");
        require(!(scenario.kind.equals("preview") || scenario.kind.equals("pool")) || weight, "Weight input missing");
        require(!scenario.kind.equals("readonly") || disabledAction, "Read-only apply control became active");
        require(integer(screen, "contentHeight") > bottom - top, "Long fixture unexpectedly lost its details or rows");
        JsonObject result = new JsonObject();
        result.addProperty("guiWidth", screen.width);
        result.addProperty("guiHeight", screen.height);
        result.addProperty("visibleFixedWidgets", fixedCount);
        result.addProperty("visibleBodyWidgets", bodyCount);
        result.addProperty("bodyTop", top);
        result.addProperty("bodyBottom", bottom);
        for (String name : List.of("panelLeft", "panelTop", "panelWidth", "panelHeight", "bodyLeft", "bodyRight")) {
            result.addProperty(name, integer(screen, name));
        }
        result.addProperty("contentHeight", integer(screen, "contentHeight"));
        result.addProperty("scroll", decimal(screen, "scroll"));
        return result;
    }

    private static void capture(Minecraft minecraft, String name) throws IOException {
        Path screenshot = minecraft.gameDirectory.toPath().resolve("screenshots").resolve(name);
        Files.createDirectories(screenshot.getParent());
        require(!Files.exists(screenshot), "Refusing to overwrite an existing original capture: " + name);
        SCREENSHOT_FINISHED.set(false);
        Screenshot.grab(minecraft.gameDirectory, name, minecraft.getMainRenderTarget(), message -> {
            try {
                require(Files.isRegularFile(screenshot) && Files.size(screenshot) > 0,
                        "Screenshot missing: " + name + " (" + message.getString() + ")");
                SCREENSHOT_FINISHED.set(true);
            } catch (Throwable failure) {
                failure.printStackTrace();
                System.exit(1);
            }
        });
    }

    /** Read-only pixel measurements on the native PNG, independent of widget geometry. */
    private static JsonObject measureTextContrast(Path screenshot, Scenario scenario, JsonObject layout) throws IOException {
        BufferedImage image = ImageIO.read(screenshot.toFile());
        require(image != null && image.getWidth() >= scenario.width && image.getHeight() >= scenario.height,
                "Native screenshot cannot be decoded at the expected GUI size");
        double scaleX = (double) image.getWidth() / scenario.width;
        double scaleY = (double) image.getHeight() / scenario.height;
        int left = layout.get("panelLeft").getAsInt(), top = layout.get("panelTop").getAsInt();
        int bottom = top + layout.get("panelHeight").getAsInt();
        int bodyLeft = layout.get("bodyLeft").getAsInt(), bodyRight = layout.get("bodyRight").getAsInt();
        int bodyTop = layout.get("bodyTop").getAsInt();
        double headerBackground = averageLuminance(image, scaleX, scaleY, left + 2, top + 3, left + 8, top + 8);
        JsonArray regions = new JsonArray();
        regions.add(textRegion(image, scaleX, scaleY, "custom heading", bodyLeft, top + 10,
                bodyRight, top + 20, headerBackground));
        regions.add(textRegion(image, scaleX, scaleY, "custom footer", bodyLeft, bottom - 20,
                bodyRight - 68, bottom - 10, headerBackground));
        if (!scenario.bottom) {
            double panelBackground = averageLuminance(image, scaleX, scaleY, bodyLeft + 2, bodyTop + 2, bodyLeft + 5, bodyTop + 6);
            regions.add(textRegion(image, scaleX, scaleY, "custom body status", bodyLeft + 8, bodyTop + 8,
                    bodyRight - 12, bodyTop + 18, panelBackground));
        }
        boolean passed = true;
        for (var region : regions) passed &= region.getAsJsonObject().get("passed").getAsBoolean();
        JsonObject result = new JsonObject();
        result.addProperty("passed", passed);
        result.addProperty("method", "Read original PNG only; linearized sRGB relative luminance in known custom text regions, compared with nearby background; no image edits");
        result.addProperty("minimumContrastRatio", 4.5);
        result.addProperty("minimumBrightTextGuiPixels", 40);
        result.addProperty("brightPixelMinimumRelativeLuminance", 0.25);
        result.addProperty("bodyStatusChecked", !scenario.bottom);
        result.add("regions", regions);
        return result;
    }

    private static JsonObject textRegion(BufferedImage image, double scaleX, double scaleY, String label,
                                         int left, int top, int right, int bottom, double background) {
        int brightPixels = 0;
        double sum = 0;
        for (int y = (int) Math.ceil(top * scaleY); y < (int) Math.floor(bottom * scaleY); y++) {
            for (int x = (int) Math.ceil(left * scaleX); x < (int) Math.floor(right * scaleX); x++) {
                double luminance = luminance(image.getRGB(x, y));
                if (luminance >= 0.25) { brightPixels++; sum += luminance; }
            }
        }
        double text = brightPixels == 0 ? 0 : sum / brightPixels;
        double ratio = (text + 0.05) / (background + 0.05);
        int minimumPixels = (int) Math.ceil(40 * scaleX * scaleY);
        JsonObject result = new JsonObject();
        result.addProperty("region", label);
        result.addProperty("brightPixels", brightPixels);
        result.addProperty("minimumBrightPixels", minimumPixels);
        result.addProperty("backgroundRelativeLuminance", background);
        result.addProperty("meanBrightTextRelativeLuminance", text);
        result.addProperty("contrastRatio", ratio);
        result.addProperty("passed", brightPixels >= minimumPixels && ratio >= 4.5);
        return result;
    }

    private static double averageLuminance(BufferedImage image, double scaleX, double scaleY,
                                           int left, int top, int right, int bottom) {
        int pixels = 0;
        double total = 0;
        for (int y = (int) Math.ceil(top * scaleY); y < (int) Math.floor(bottom * scaleY); y++) {
            for (int x = (int) Math.ceil(left * scaleX); x < (int) Math.floor(right * scaleX); x++) {
                total += luminance(image.getRGB(x, y)); pixels++;
            }
        }
        return total / Math.max(1, pixels);
    }

    private static double luminance(int rgb) {
        return 0.2126 * linear((rgb >>> 16) & 255) + 0.7152 * linear((rgb >>> 8) & 255) + 0.0722 * linear(rgb & 255);
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private static void finish(Minecraft minecraft) throws IOException {
        // Refresh payloads after closing must not steal the player's current screen.
        minecraft.screen.onClose();
        Screen afterClose = minecraft.screen;
        JsonObject late = fixture("sources");
        late.addProperty("open", false);
        ClientScreens.receive(late);
        require(minecraft.screen == afterClose, "Late response reopened a closed editor");
        JsonObject result = new JsonObject();
        result.addProperty("passed", true);
        result.addProperty("fixtureOnly", true);
        result.addProperty("scope", "synthetic-client-layout-demo-no-world");
        result.addProperty("worldOpened", false);
        result.addProperty("serverConnected", false);
        result.addProperty("networkActionsInvoked", 0);
        result.addProperty("lateResponseIgnored", true);
        result.addProperty("originalScreenshotTextContrastChecked", true);
        result.add("plannedScenarios", plannedScenarios());
        result.add("scenarios", RESULTS);
        Files.writeString(minecraft.gameDirectory.toPath().resolve("client-smoke-result.json"), result.toString());
        System.out.println("LOOT_RECIPE_MANAGER_CLIENT_SMOKE_PASS " + result);
        stage = 99;
        System.exit(0);
    }

    private static JsonObject fixture(String kind) {
        JsonObject view = new JsonObject();
        view.addProperty("open", true);
        view.addProperty("title", "Loot and Recipe Manager");
        view.addProperty("mode", kind);
        view.addProperty("version", 7);
        view.addProperty("query", "relic");
        view.addProperty("status", "Hosted rendering fixture — no server connected");
        view.addProperty("search", kind.equals("sources"));
        JsonArray lines = new JsonArray();
        if (kind.equals("preview")) {
            lines.add("Review before applying. Scope: only the direct relic entry in lrm_fixture:chests/selected, pool 0. Other source tables remain unchanged.");
            lines.add("Progression warning: this fixture represents an item that may be needed by another mod. Recipe, quest and advancement eligibility are not changed or granted by this edit.");
            lines.add("Before: relative entry weight 10. After: relative entry weight 5. The other three entries keep weights 20, 30 and 40, so their normalized shares also change.");
            lines.add("Odds are conditional: the pool and its entries contain conditions. Relative weight is not a percentage, and per-roll selection does not imply at-least-one-per-container probability.");
            lines.add("Related pool changes: the selected entry becomes less frequent relative to its siblings. Nested and scripted modifiers may still add the same item elsewhere.");
            lines.add("No estimate is shown for this fixture. Inspect the source conditions before choosing whether to apply.");
        } else if (kind.equals("readonly")) {
            lines.add("Read-only source: this fixture describes a scripted loot modifier whose runtime conditions cannot be resolved by the editor.");
            lines.add("Discovered item references are useful for navigation but do not prove a complete list of ways to obtain the item.");
            lines.add("Unknown odds. No probability estimate or source toggle is available for this mechanic.");
        } else {
            lines.add("Discoverable sources and related pool entries. Select a source to inspect its scope.");
        }
        view.add("lines", lines);
        JsonArray rows = new JsonArray();
        for (int i = 0; i < 12; i++) {
            JsonObject row = new JsonObject();
            row.addProperty("title", "Relic " + (i + 1) + " · lrm_fixture:items/relic_" + i);
            row.addProperty("subtitle", "Chest loot · lrm_fixture:chests/selected · pool 0 · entry " + i
                    + " · relative weight " + (i + 1) + " · conditional selection");
            JsonObject request = new JsonObject();
            request.addProperty("action", "fixture_only_do_not_send");
            request.addProperty("id", "lrm_fixture:items/relic_" + i);
            if (!kind.equals("readonly")) row.add("request", request);
            rows.add(row);
        }
        view.add("rows", rows);
        JsonArray actions = new JsonArray();
        actions.add(action(kind.equals("readonly") ? "Apply unavailable" : "Review exact source scope", !kind.equals("readonly")));
        actions.add(action("Back to related pool", true));
        actions.add(action("Export current rules", true));
        actions.add(action("View backups and rollback", true));
        view.add("actions", actions);
        if (kind.equals("preview") || kind.equals("pool")) {
            JsonObject input = new JsonObject();
            input.addProperty("value", 5);
            JsonObject request = new JsonObject();
            request.addProperty("action", "fixture_only_do_not_send");
            input.add("request", request);
            view.add("weightInput", input);
        }
        return view;
    }

    private static JsonArray plannedScenarios() {
        JsonArray planned = new JsonArray();
        for (Scenario scenario : SCENARIOS) planned.add(scenario.name);
        return planned;
    }

    private static JsonObject action(String label, boolean enabled) {
        JsonObject action = new JsonObject();
        action.addProperty("label", label);
        action.addProperty("enabled", enabled);
        JsonObject request = new JsonObject();
        request.addProperty("action", "fixture_only_do_not_send");
        action.add("request", request);
        return action;
    }

    private static int integer(Object instance, String name) throws ReflectiveOperationException {
        return field(name).getInt(instance);
    }

    private static double decimal(Object instance, String name) throws ReflectiveOperationException {
        return field(name).getDouble(instance);
    }

    private static Field field(String name) throws ReflectiveOperationException {
        Field field = ManagerScreen.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void advance(int next) {
        stage = next;
        frames = 0;
    }

    private record Scenario(String name, String kind, int width, int height, boolean bottom) {}
    private record Rect(int left, int top, int right, int bottom, String label) {
        boolean intersects(Rect other) {
            return left < other.right && right > other.left && top < other.bottom && bottom > other.top;
        }
    }
}
