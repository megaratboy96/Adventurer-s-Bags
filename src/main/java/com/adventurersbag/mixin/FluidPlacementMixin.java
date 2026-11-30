package com.adventurersbag.mixin;

import com.adventurersbag.dimension.BagChunkProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FlowingFluid.class)
abstract class FluidPlacementMixin {
    @Inject(method = "canSpreadTo", at = @At("HEAD"), cancellable = true)
    private void checkDestination(BlockGetter level, BlockPos from, BlockState fromState,
                                  Direction direction, BlockPos to, BlockState toState,
                                  FluidState toFluid, Fluid fluid, CallbackInfoReturnable<Boolean> result) {
        if (BagChunkProtection.blocksFluid(level, to)) result.setReturnValue(false);
    }
}
