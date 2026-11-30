package com.adventurersbag.client;

import com.adventurersbag.block.BagBlock;
import com.adventurersbag.item.AdventurersBagItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

final class BagBlockRenderer implements BlockEntityRenderer<BagBlock.Storage> {
    private final ItemStack stack = new ItemStack(AdventurersBagItems.ADVENTURERS_BAG.get());

    @Override public void render(BagBlock.Storage bag, float tick, PoseStack pose,
            MultiBufferSource buffers, int light, int overlay) {
        var state = bag.getBlockState();
        var facing = state.getValue(BagBlock.FACING);
        boolean wall = state.getValue(BagBlock.WALL);
        double offset = BagBlock.offset(state);
        pose.pushPose();
        pose.translate(0.5 - facing.getStepX() * offset, 0.5, 0.5 - facing.getStepZ() * offset);
        pose.mulPose(Axis.YP.rotationDegrees(180 - facing.toYRot()));
        if (wall) pose.translate(0, 0, 0.172);
        BagClientRegistration.setRenderDye(stack, bag.color());
        var model = bag.color() >= 0
                ? (wall ? PlacedBagRenderer.DYED_WALL_MODEL : PlacedBagRenderer.DYED_MODEL)
                : (wall ? PlacedBagRenderer.WALL_MODEL : PlacedBagRenderer.MODEL);
        var client = Minecraft.getInstance();
        client.getItemRenderer().render(stack, ItemDisplayContext.NONE, false, pose, buffers,
                light, overlay, client.getModelManager().getModel(model));
        pose.popPose();
    }
}
