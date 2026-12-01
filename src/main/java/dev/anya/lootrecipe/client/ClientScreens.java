package dev.anya.lootrecipe.client;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Client-only dispatch. The server is the authority for every displayed action. */
public final class ClientScreens {
    private ClientScreens() {}

    /** Called on the client main thread by the response payload handler. */
    public static void receive(JsonObject view) {
        Minecraft minecraft = Minecraft.getInstance();
        if (view == null) return;
        if (ManagerScreen.flag(view, "close", false)) {
            if (minecraft.screen instanceof ManagerScreen screen) screen.onClose();
            String message = ManagerScreen.string(view, "message", "");
            if (!message.isBlank() && minecraft.player != null) {
                minecraft.player.displayClientMessage(Component.literal(message), false);
            }
            return;
        }
        if (minecraft.screen instanceof ManagerScreen screen) {
            screen.accept(view);
        } else if (ManagerScreen.flag(view, "open", false)) {
            // Ordinary refresh responses must not reopen a screen the player closed.
            minecraft.setScreen(new ManagerScreen(view, minecraft.screen));
        }
    }
}
