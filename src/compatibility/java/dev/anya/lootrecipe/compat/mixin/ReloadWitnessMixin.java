package dev.anya.lootrecipe.compat.mixin;
import dev.anya.lootrecipe.compat.ReloadWitness;
import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(MinecraftServer.class)
public abstract class ReloadWitnessMixin {
    @Inject(method="reloadResources(Ljava/util/Collection;)Ljava/util/concurrent/CompletableFuture;",at=@At("HEAD"))
    private void begin(Collection<String> packs,CallbackInfoReturnable<CompletableFuture<Void>> cir){ReloadWitness.starting();}
    @Inject(method="reloadResources(Ljava/util/Collection;)Ljava/util/concurrent/CompletableFuture;",at=@At("RETURN"))
    private void end(Collection<String> packs,CallbackInfoReturnable<CompletableFuture<Void>> cir){ReloadWitness.returned(cir.getReturnValue());}
}
