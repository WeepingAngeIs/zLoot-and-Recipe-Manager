package dev.anya.lootrecipe.client;

import dev.anya.lootrecipe.LootRecipeManager;
import dev.anya.lootrecipe.net.ManagerNetwork;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@EventBusSubscriber(modid=LootRecipeManager.ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class ClientSetup {
    private ClientSetup() {}
    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event){event.enqueueWork(()->ManagerNetwork.setClientReceiver(ClientScreens::receive));}
}
