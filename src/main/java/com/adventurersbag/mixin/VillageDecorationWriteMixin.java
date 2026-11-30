package com.adventurersbag.mixin;

import com.adventurersbag.entity.AdventurersBagsVillageStructure;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WorldGenRegion.class)
public abstract class VillageDecorationWriteMixin {
    @Inject(method = "setBlock", at = @At("HEAD"), cancellable = true)
    private void adventurersbag$protectVillage(BlockPos pos, BlockState state, int flags, int recursion,
                                               CallbackInfoReturnable<Boolean> callback) {
        if (AdventurersBagsVillageStructure.protectsDecorationAt(pos)) callback.setReturnValue(false);
    }
}
