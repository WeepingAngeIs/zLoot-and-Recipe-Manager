package dev.anya.lootrecipe.gametest.mixin;

import dev.anya.lootrecipe.gametest.GameTestPacing;
import net.minecraft.gametest.framework.GameTestServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only packaged in the disposable fixture archive, never in the production mod. */
@Mixin(GameTestServer.class)
public abstract class GameTestPacingMixin {
    // Vanilla GameTestServer only drains queued tasks here and does not wait.
    // Keep that drain intact, then give asynchronous reload work normal wall time.
    @Inject(method = "waitUntilNextTick()V", at = @At("RETURN"))
    private void lootRecipeManagerTest$paceTicks(CallbackInfo callback) {
        GameTestPacing.awaitNextTick();
    }
}
