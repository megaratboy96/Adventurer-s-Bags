package com.adventurersbag.mixin;

import com.adventurersbag.dimension.BagWorldRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep vanilla frame detection and ignition, adding registered bag dimensions. */
@Mixin(BaseFireBlock.class)
abstract class BagPortalCreationMixin {
    @Inject(method = "inPortalDimension", at = @At("HEAD"), cancellable = true)
    private static void adventurersbag$allowBagPortal(Level level, CallbackInfoReturnable<Boolean> result) {
        if (BagWorldRules.isBag(level)) result.setReturnValue(true);
    }
}
