package dev.anya.lootrecipe.gametest;

import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Disposable hosted-test content. This source set is excluded from the deliverable JAR. */
@Mod(ManagerTestMod.ID)
public final class ManagerTestMod {
    public static final String ID = "loot_recipe_manager_test";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    public static final DeferredItem<Item> RELIC = ITEMS.register("relic",
            () -> new Item(new Item.Properties().stacksTo(16)));

    public ManagerTestMod(IEventBus bus) {
        RuntimeIdentityProbe.verifyIfRequested();
        GameTestWatchdog.startIfRequested(FMLPaths.GAMEDIR.get());
        ITEMS.register(bus);
        bus.addListener((RegisterGameTestsEvent event) -> event.register(ManagerGameTests.class));
    }
}
