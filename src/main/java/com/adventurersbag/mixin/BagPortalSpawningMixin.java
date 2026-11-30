package com.adventurersbag.mixin;

import com.adventurersbag.dimension.BagWorldRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Portal random ticks only generate zombified piglins; travel and effects are separate. */
@Mixin(NetherPortalBlock.class)
abstract class BagPortalSpawningMixin {
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void adventurersbag$preventPortalSpawns(BlockState state, ServerLevel level, BlockPos pos,
                                                    RandomSource random, CallbackInfo callback) {
        if (BagWorldRules.isBag(level)) callback.cancel();
    }
}
