package dev.anya.lootrecipe.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.anya.lootrecipe.net.ManagerNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * A deliberately small server-driven editor. No edit is inferred or performed here:
 * rows and buttons carry requests supplied by the server, which rechecks permission,
 * revision and preview validity when each request arrives.
 */
public final class ManagerScreen extends Screen {
    private static final int PAD = 12;
    private static final int TEXT = 0xFFE8EAF5;
    private static final int MUTED = 0xFFB8BED6;
    private static final int ACCENT = 0xFFD6C2FF;
    private static final int LINE = 10;

    private final Screen previous;
    private JsonObject view;
    private final List<TextBlock> text = new ArrayList<>();
    private final List<PlacedWidget> contentWidgets = new ArrayList<>();
    private EditBox search;
    private EditBox weight;
    private Button searchButton;
    private Button weightButton;
    private int panelLeft;
    private int panelTop;
    private int panelWidth;
    private int panelHeight;
    private int bodyLeft;
    private int bodyRight;
    private int bodyTop;
    private int bodyBottom;
    private int bodyWidth;
    private int contentHeight;
    private double scroll;
    private long requestStarted;
    private boolean busy;
    private String localStatus = "";

    ManagerScreen(JsonObject view, Screen previous) {
        super(Component.literal("Loot and Recipe Manager"));
        this.view = view.deepCopy();
        this.previous = previous;
    }

    public void accept(JsonObject next) {
        if (number(next, "version", 0) < number(view, "version", 0)) return;
        view = next.deepCopy();
        busy = false;
        localStatus = "";
        scroll = 0;
        // An asynchronous response must not carry keyboard/drag focus from the
        // old source or weight input into a newly displayed apply preview.
        setFocused(null);
        setDragging(false);
        clearWidgets();
        init();
    }

    @Override
    protected void init() {
        text.clear();
        contentWidgets.clear();
        search = null;
        weight = null;
        searchButton = null;
        weightButton = null;
        // Keep substantial clear world space on every side, including 320x240.
        // All backing is local to this panel; never dim or blur the whole world.
        panelWidth = Math.min(width - 16, Math.min(456, Math.max(240, width - 64)));
        panelHeight = Math.min(300, height - 48);
        panelLeft = (width - panelWidth) / 2;
        panelTop = (height - panelHeight) / 2;
        bodyLeft = panelLeft + PAD;
        bodyRight = panelLeft + panelWidth - PAD;
        bodyWidth = bodyRight - bodyLeft;
        int toolbarY = panelTop + 40;

        if (flag(view, "search", false)) {
            search = addRenderableWidget(new EditBox(font, bodyLeft, toolbarY,
                    Math.max(60, bodyWidth - 66), 20, Component.literal("Item name or registry ID")));
            search.setMaxLength(100);
            search.setValue(string(view, "query", ""));
            search.setHint(Component.literal("Item name or namespace:item"));
            searchButton = addRenderableWidget(Button.builder(Component.literal("Search"), b -> search())
                    .bounds(bodyRight - 60, toolbarY, 60, 20).build());
            toolbarY += 26;
            setInitialFocus(search);
        }

        if (view.has("weightInput") && view.get("weightInput").isJsonObject()) {
            JsonObject input = view.getAsJsonObject("weightInput");
            int labelWidth = Math.min(60, bodyWidth / 4);
            int buttonWidth = Math.min(100, bodyWidth / 2);
            int fieldWidth = Math.max(36, bodyWidth - labelWidth - buttonWidth - 12);
            weight = addRenderableWidget(new EditBox(font, bodyLeft + labelWidth, toolbarY,
                    fieldWidth, 20, Component.literal("Relative weight")));
            weight.setMaxLength(10);
            weight.setFilter(s -> s.isEmpty() || s.chars().allMatch(Character::isDigit));
            weight.setValue(Long.toString(Math.max(0, number(input, "value", 1))));
            weightButton = addRenderableWidget(Button.builder(Component.literal("Preview weight"), b -> previewWeight())
                    .bounds(bodyRight - buttonWidth, toolbarY, buttonWidth, 20).build());
            toolbarY += 26;
        }

        bodyTop = toolbarY;
        bodyBottom = panelTop + panelHeight - 34;
        int y = 8;
        String status = string(view, "status", "");
        if (!status.isBlank()) y = addText(status, y, ACCENT) + 7;
        for (JsonElement element : array(view, "lines")) {
            if (element.isJsonPrimitive()) y = addText(element.getAsString(), y, TEXT) + 6;
        }

        for (JsonElement element : array(view, "rows")) {
            if (!element.isJsonObject()) continue;
            JsonObject row = element.getAsJsonObject();
            String rowTitle = string(row, "title", "Source");
            String subtitle = string(row, "subtitle", "");
            JsonObject request = object(row, "request");
            SourceRow widget = new SourceRow(rowTitle, subtitle, request);
            addWidget(widget);
            contentWidgets.add(new PlacedWidget(widget, y, request != null));
            y += widget.getHeight() + 5;
        }

        JsonArray actions = array(view, "actions");
        if (!actions.isEmpty()) y += 6;
        // Full-width actions stay readable even at GUI scale 4 / 320 px wide.
        for (JsonElement element : actions) {
            if (!element.isJsonObject()) continue;
            JsonObject action = element.getAsJsonObject();
            JsonObject request = object(action, "request");
            Button button = Button.builder(Component.literal(string(action, "label", "Continue")),
                    b -> send(request)).bounds(bodyLeft + 7, 0, bodyWidth - 22, 20).build();
            addWidget(button);
            contentWidgets.add(new PlacedWidget(button, y,
                    request != null && flag(action, "enabled", true)));
            y += 25;
        }
        contentHeight = y + 5;
        scroll = Math.min(scroll, maximumScroll());
        updatePositions();

        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose())
                .bounds(bodyRight - 60, panelTop + panelHeight - 26, 60, 20).build());
    }

    private int addText(String value, int y, int color) {
        List<FormattedCharSequence> lines = font.split(Component.literal(value), Math.max(60, bodyWidth - 24));
        for (FormattedCharSequence line : lines) {
            text.add(new TextBlock(y, line, color));
            y += LINE;
        }
        return y;
    }

    private void search() {
        if (search == null || busy) return;
        JsonObject request = new JsonObject();
        request.addProperty("action", "search");
        request.addProperty("query", search.getValue().trim());
        request.addProperty("page", 0);
        send(request);
    }

    private void previewWeight() {
        if (weight == null || busy) return;
        try {
            int value = Integer.parseInt(weight.getValue());
            if (value < 0) throw new NumberFormatException();
            JsonObject request = object(view.getAsJsonObject("weightInput"), "request");
            if (request == null) return;
            request = request.deepCopy();
            request.addProperty("value", value);
            send(request);
        } catch (NumberFormatException ex) {
            localStatus = "Enter a non-negative whole number within the integer range.";
        }
    }

    private void send(JsonObject request) {
        if (request == null || busy) return;
        busy = true;
        requestStarted = System.currentTimeMillis();
        localStatus = "Waiting for server…";
        updatePositions();
        ManagerNetwork.sendRequest(request.deepCopy());
    }

    @Override
    public void tick() {
        super.tick();
        if (busy && System.currentTimeMillis() - requestStarted > 15_000) {
            busy = false;
            localStatus = "No response yet. You can retry or close.";
            updatePositions();
        }
    }

    private double maximumScroll() {
        return Math.max(0, contentHeight - (bodyBottom - bodyTop));
    }

    private void updatePositions() {
        for (PlacedWidget placed : contentWidgets) {
            AbstractWidget widget = placed.widget();
            widget.setY(bodyTop + placed.offset() - (int) scroll);
            widget.visible = widget.getY() + widget.getHeight() > bodyTop && widget.getY() < bodyBottom;
            boolean fullyVisible = widget.getY() >= bodyTop && widget.getY() + widget.getHeight() <= bodyBottom;
            // In particular, Apply cannot be activated through a thin clipped
            // slice at the edge of a long preview, or through hidden old focus.
            widget.active = placed.allowed() && !busy && widget.visible
                    && (!(widget instanceof Button) || fullyVisible);
        }
        if (searchButton != null) searchButton.active = !busy;
        if (weightButton != null) weightButton.active = !busy;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(panelLeft, panelTop, panelLeft + panelWidth, panelTop + panelHeight, 0xCC101827);
        graphics.fill(panelLeft, panelTop, panelLeft + panelWidth, panelTop + 34, 0xB80D1424);
        graphics.fill(panelLeft, panelTop + panelHeight - 30, panelLeft + panelWidth,
                panelTop + panelHeight, 0xB80D1424);
        graphics.fill(panelLeft, panelTop, panelLeft + panelWidth, panelTop + 1, 0xFFAE98DE);
    }

    @Override
    protected void renderBlurredBackground(float partialTick) {
        // This editor must keep the live world clear, regardless of menu-blur settings.
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // In 1.21.1 Screen.render draws renderBackground before its registered
        // widgets. Run it once, first; a final super call would cover our text.
        super.render(graphics, mouseX, mouseY, partialTick);
        String heading = font.plainSubstrByWidth(string(view, "title", "Loot and Recipe Manager"), bodyWidth);
        graphics.drawString(font, heading, bodyLeft, panelTop + 10, TEXT, false);
        graphics.drawString(font, "Server revision " + number(view, "version", 0), bodyLeft, panelTop + 22, MUTED, false);
        if (weight != null) graphics.drawString(font, "Weight", bodyLeft, weight.getY() + 6, MUTED, false);

        updatePositions();
        graphics.enableScissor(bodyLeft, bodyTop, bodyRight, bodyBottom);
        for (TextBlock block : text) {
            int y = bodyTop + block.offset() - (int) scroll;
            if (y + LINE >= bodyTop && y <= bodyBottom) {
                graphics.drawString(font, block.line(), bodyLeft + 8, y, block.color(), false);
            }
        }
        for (PlacedWidget placed : contentWidgets) {
            placed.widget().render(graphics, mouseX, mouseY, partialTick);
        }
        graphics.disableScissor();

        if (maximumScroll() > 0) {
            int viewport = bodyBottom - bodyTop;
            int handle = Math.max(14, viewport * viewport / Math.max(1, contentHeight));
            int position = bodyTop + (int) ((viewport - handle) * scroll / maximumScroll());
            graphics.fill(bodyRight - 5, bodyTop + 2, bodyRight - 2, bodyBottom - 2, 0xFF303953);
            graphics.fill(bodyRight - 5, position, bodyRight - 2, position + handle, 0xFFAE98DE);
        }

        String footer = localStatus.isBlank() ? "Scroll to review" : localStatus;
        graphics.drawString(font, font.plainSubstrByWidth(footer, Math.max(20, bodyWidth - 68)),
                bodyLeft, panelTop + panelHeight - 20, localStatus.isBlank() ? MUTED : ACCENT, false);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (mouseX >= bodyLeft && mouseX <= bodyRight && mouseY >= bodyTop && mouseY <= bodyBottom) {
            scroll = Math.max(0, Math.min(maximumScroll(), scroll - vertical * 28));
            updatePositions();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (mouseY >= bodyTop && mouseY <= bodyBottom && mouseX >= bodyLeft && mouseX <= bodyRight) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        // Scissoring is visual only: never allow clipped rows to receive an outside click.
        for (PlacedWidget placed : contentWidgets) placed.widget().visible = false;
        boolean handled = super.mouseClicked(mouseX, mouseY, button);
        updatePositions();
        return handled;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && search != null && search.isFocused()) {
            search();
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && weight != null && weight.isFocused()) {
            previewWeight();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_PAGE_DOWN || keyCode == GLFW.GLFW_KEY_PAGE_UP) {
            scroll = Math.max(0, Math.min(maximumScroll(), scroll +
                    (keyCode == GLFW.GLFW_KEY_PAGE_DOWN ? 1 : -1) * (bodyBottom - bodyTop - 12)));
            updatePositions();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(previous);
    }

    static String string(JsonObject object, String name, String fallback) {
        JsonElement value = object.get(name);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : fallback;
    }

    static boolean flag(JsonObject object, String name, boolean fallback) {
        JsonElement value = object.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() ? value.getAsBoolean() : fallback;
    }

    private static long number(JsonObject object, String name, long fallback) {
        JsonElement value = object.get(name);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return fallback;
        try { return value.getAsLong(); } catch (NumberFormatException ex) { return fallback; }
    }

    private static JsonArray array(JsonObject object, String name) {
        JsonElement value = object.get(name);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : new JsonArray();
    }

    private static JsonObject object(JsonObject object, String name) {
        JsonElement value = object.get(name);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }

    private record TextBlock(int offset, FormattedCharSequence line, int color) {}
    private record PlacedWidget(AbstractWidget widget, int offset, boolean allowed) {}

    private final class SourceRow extends AbstractWidget {
        private final List<FormattedCharSequence> titleLines;
        private final List<FormattedCharSequence> subtitleLines;
        private final JsonObject request;

        SourceRow(String title, String subtitle, JsonObject request) {
            super(bodyLeft + 7, 0, bodyWidth - 22, 20, Component.literal(title + ". " + subtitle));
            this.request = request == null ? null : request.deepCopy();
            List<FormattedCharSequence> fullTitle = font.split(Component.literal(title), getWidth() - 12);
            List<FormattedCharSequence> fullSubtitle = font.split(Component.literal(subtitle), getWidth() - 12);
            titleLines = new ArrayList<>(fullTitle.subList(0, Math.min(2, fullTitle.size())));
            subtitleLines = new ArrayList<>(fullSubtitle.subList(0, Math.min(3, fullSubtitle.size())));
            setHeight(10 + LINE * (titleLines.size() + subtitleLines.size()));
            if (fullTitle.size() > titleLines.size() || fullSubtitle.size() > subtitleLines.size()) {
                setTooltip(Tooltip.create(Component.literal(title + "\n" + subtitle)));
            }
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(),
                    isHoveredOrFocused() && active ? 0xEE3D3A5B : 0xD9262E47);
            if (isFocused()) {
                graphics.fill(getX(), getY(), getX() + 2, getY() + getHeight(), ACCENT);
            }
            int y = getY() + 5;
            for (FormattedCharSequence line : titleLines) {
                graphics.drawString(font, line, getX() + 6, y, active ? TEXT : MUTED, false);
                y += LINE;
            }
            for (FormattedCharSequence line : subtitleLines) {
                graphics.drawString(font, line, getX() + 6, y, MUTED, false);
                y += LINE;
            }
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            send(request);
        }

        @Override
        public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
            if (active && visible && isFocused() && (keyCode == GLFW.GLFW_KEY_ENTER ||
                    keyCode == GLFW.GLFW_KEY_KP_ENTER || keyCode == GLFW.GLFW_KEY_SPACE)) {
                send(request);
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput narration) {
            defaultButtonNarrationText(narration);
        }
    }
}
