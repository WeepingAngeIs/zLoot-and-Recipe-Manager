package dev.anya.lootrecipe.mixin;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import dev.anya.lootrecipe.RuntimeHooks;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SimpleJsonResourceReloadListener.class)
public abstract class ResourceScanMixin {
    @Inject(method = "scanDirectory(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/lang/String;Lcom/google/gson/Gson;Ljava/util/Map;)V", at = @At("RETURN"))
    private static void lootRecipeManager$scan(ResourceManager manager, String directory, Gson gson,
            Map<ResourceLocation, JsonElement> output, CallbackInfo ci) {
        RuntimeHooks.scan(manager, directory, output);
    }
}
