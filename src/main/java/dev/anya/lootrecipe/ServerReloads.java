package dev.anya.lootrecipe;

import dev.anya.lootrecipe.core.ReloadGate;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.server.MinecraftServer;

/** Resource reload exclusion also covers the manager's commit/rollback interval. */
public final class ServerReloads {
    private static final ThreadLocal<MinecraftServer> MANAGER_CALL=new ThreadLocal<>();
    private ServerReloads(){}
    public interface Access {ReloadGate lrmReloadGate();}

    public static boolean active(MinecraftServer server){return ((Access)server).lrmReloadGate().active();}

    public static CompletableFuture<Void> managerReload(MinecraftServer server){
        if(MANAGER_CALL.get()!=null)throw new IllegalStateException("Unexpected nested manager reload invocation");
        MANAGER_CALL.set(server);
        try{return server.reloadResources(server.getPackRepository().getSelectedIds());}
        finally{MANAGER_CALL.remove();}
    }

    public static CompletableFuture<Void> run(MinecraftServer server,ReloadGate gate,
            Supplier<CompletableFuture<Void>> operation){
        boolean own=MANAGER_CALL.get()==server;
        // Consume before the native method pumps tasks. An external reload nested
        // inside that wait must never inherit the manager's one-call permission.
        if(own)MANAGER_CALL.remove();
        if(!own&&ManagerService.editing(server))return CompletableFuture.failedFuture(
                new IllegalStateException("A Loot Manager edit is being verified; wait for its result before reloading."));
        return gate.run(operation);
    }
}
