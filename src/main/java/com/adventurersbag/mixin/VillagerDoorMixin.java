package com.adventurersbag.mixin;

import com.adventurersbag.dimension.BagWorldRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DoorBlock.class)
abstract class VillagerDoorMixin {
    @Inject(method = "setOpen", at = @At("HEAD"), cancellable = true)
    private void checkVillagerDoor(Entity entity, Level level, BlockState state, BlockPos pos, boolean open,
                                   CallbackInfo callback) {
        if (entity instanceof Villager && !BagWorldRules.mayVillagerEdit(level, pos)) callback.cancel();
    }
}
