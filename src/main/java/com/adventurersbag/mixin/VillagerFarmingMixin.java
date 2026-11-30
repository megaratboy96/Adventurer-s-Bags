package com.adventurersbag.mixin;

import com.adventurersbag.dimension.BagWorldRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.HarvestFarmland;
import net.minecraft.world.entity.ai.behavior.UseBonemeal;
import net.minecraft.world.entity.npc.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({HarvestFarmland.class, UseBonemeal.class})
abstract class VillagerFarmingMixin {
    @Inject(method = "checkExtraStartConditions(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;)Z",
            at = @At("HEAD"), cancellable = true)
    private void checkSettings(ServerLevel level, Villager villager, CallbackInfoReturnable<Boolean> result) {
        if (!BagWorldRules.villagersWork(level)) result.setReturnValue(false);
    }

    @Inject(method = "canStillUse(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/Villager;J)Z",
            at = @At("HEAD"), cancellable = true)
    private void checkSettingsWhileWorking(ServerLevel level, Villager villager, long time,
                                           CallbackInfoReturnable<Boolean> result) {
        if (!BagWorldRules.villagersWork(level)) result.setReturnValue(false);
    }

    @Inject(method = "validPos", at = @At("HEAD"), cancellable = true)
    private void checkCropLocation(BlockPos pos, ServerLevel level, CallbackInfoReturnable<Boolean> result) {
        if (!BagWorldRules.mayVillagerEdit(level, pos)) result.setReturnValue(false);
    }
}
