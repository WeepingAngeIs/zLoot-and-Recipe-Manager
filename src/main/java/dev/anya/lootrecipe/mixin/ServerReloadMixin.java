package dev.anya.lootrecipe.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.anya.lootrecipe.ServerReloads;
import dev.anya.lootrecipe.core.ReloadGate;
import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(MinecraftServer.class)
public abstract class ServerReloadMixin implements ServerReloads.Access {
    @Unique private final ReloadGate lootManagerReloadGate=new ReloadGate();
    @Override public ReloadGate lrmReloadGate(){return lootManagerReloadGate;}

    @WrapMethod(method="reloadResources(Ljava/util/Collection;)Ljava/util/concurrent/CompletableFuture;")
    private CompletableFuture<Void> guardReload(Collection<String> packs,Operation<CompletableFuture<Void>> original){
        return ServerReloads.run((MinecraftServer)(Object)this,lootManagerReloadGate,()->original.call(packs));
    }
}
