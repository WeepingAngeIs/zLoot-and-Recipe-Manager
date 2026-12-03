package dev.anya.lootrecipe.compat;

import java.util.Set;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod(CompatFiles.ID)
public final class CompatibilityFixture {
    public CompatibilityFixture(IEventBus bus) {
        try {
            CompatFiles.guard();
            CompatibilityIdentity.verify();
            if(CompatFiles.KIND.equals("server"))
                Class.forName("dev.anya.lootrecipe.compat."+(CompatFiles.PHASE.equals("stack")
                        ?"StackServerDriver":CompatFiles.PHASE.startsWith("chest-")?"ChestRestartServerDriver":Set.of("chests","nested-chests","nested-restore").contains(CompatFiles.PHASE)?"ChestServerDriver":CompatFiles.PHASE.equals("crafting")?"CraftingServerDriver":CompatFiles.PHASE.startsWith("recovery-")
                        ?"RecoveryServerDriver":"DedicatedServerDriver")).getConstructor().newInstance();
        } catch(Exception e){throw new IllegalStateException("Hosted compatibility setup failed",e);}
    }
}
