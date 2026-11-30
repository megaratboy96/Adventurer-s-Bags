package com.adventurersbag.mixin;

import com.adventurersbag.entity.PlacedBag;
import com.adventurersbag.item.BagItem;
import net.minecraft.server.commands.KillCommand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.Collection;

@Mixin(KillCommand.class)
abstract class KillCommandMixin {
    @ModifyVariable(method = "kill", at = @At("HEAD"), argsOnly = true)
    private static Collection<? extends Entity> keepBags(Collection<? extends Entity> targets) {
        return targets.stream().filter(entity -> !(entity instanceof PlacedBag)
                && !(entity instanceof ItemEntity item && item.getItem().getItem() instanceof BagItem)).toList();
    }
}
