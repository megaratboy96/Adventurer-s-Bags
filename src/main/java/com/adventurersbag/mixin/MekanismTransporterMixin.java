package com.adventurersbag.mixin;

import com.adventurersbag.compat.MekanismBulkSource;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.IItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Pseudo
@Mixin(targets = "mekanism.common.content.network.transmitter.LogisticalTransporterBase", remap = false)
public abstract class MekanismTransporterMixin {
    @ModifyArg(method = "onUpdateServer", at = @At(value = "INVOKE", target =
            "Lmekanism/common/lib/inventory/TransitRequest;anyItem(Lnet/neoforged/neoforge/items/IItemHandler;I)Lmekanism/common/lib/inventory/TransitRequest;"),
            index = 0, require = 0)
    private IItemHandler adventurersbag$bulkPullSource(IItemHandler source) {
        // Mekanism keeps this same handler for simulation and for the final
        // withdrawal. Evolved Mekanism handles oversized stacks in transit.
        if (source instanceof MekanismBulkSource bag && ModList.get().isLoaded("evolvedmekanism")) {
            return bag.mekanismPullHandler();
        }
        return source;
    }
}
