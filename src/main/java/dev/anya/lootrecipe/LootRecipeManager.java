package dev.anya.lootrecipe;

import dev.anya.lootrecipe.net.ManagerNetwork;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

@Mod(LootRecipeManager.ID)
public final class LootRecipeManager {
    public static final String ID = "loot_recipe_manager";
    public LootRecipeManager(IEventBus modBus) {
        try { new ManagerService(FMLPaths.CONFIGDIR.get().resolve(ID)); }
        catch(Exception e) { throw new IllegalStateException("Cannot safely load Loot and Recipe Manager rules. Preserve config/loot_recipe_manager and inspect the cause.",e); }
        modBus.addListener(ManagerNetwork::register);
        NeoForge.EVENT_BUS.addListener(this::commands);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.tick.ServerTickEvent.Post e)->ManagerService.get().tick());
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e)->ManagerService.get().start(e.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e)->{ManagerService.get().stop();ManagerNetwork.clear();});
        NeoForge.EVENT_BUS.addListener((OnDatapackSyncEvent e)->{if(e.getPlayer()==null)ManagerService.get().reloaded();});
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e)->{
            if(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer player){ManagerService.get().disconnected(player);ManagerNetwork.forget(player.getUUID());}
        });
    }
    private void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lootmanager").requires(source->source.hasPermission(2))
            .executes(context->{
                var player=context.getSource().getPlayerOrException();
                var view=ManagerService.get().request(player,JsonViews.request("open"));view.addProperty("open",true);
                ManagerNetwork.sendView(player,view);return 1;
            })
            .then(Commands.literal("status").executes(context->{
                context.getSource().sendSuccess(()->Component.literal("Loot and Recipe Manager revision "+ManagerService.get().version()+", overrides "+ManagerService.get().rules().size()+", busy "+ManagerService.get().busy()),false);return 1;
            })));
    }
}
