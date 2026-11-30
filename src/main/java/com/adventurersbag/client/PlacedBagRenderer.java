package com.adventurersbag.client;

import com.adventurersbag.entity.PlacedBag;
import com.adventurersbag.item.AdventurersBagItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

final class PlacedBagRenderer extends EntityRenderer<PlacedBag> {
    static final ModelResourceLocation MODEL = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath("adventurersbag", "item/placed_bag"));
    static final ModelResourceLocation WALL_MODEL = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath("adventurersbag", "item/wall_bag"));
    static final ModelResourceLocation DYED_MODEL = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath("adventurersbag", "item/placed_bag_dyed"));
    static final ModelResourceLocation DYED_WALL_MODEL = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath("adventurersbag", "item/wall_bag_dyed"));
    private final ItemStack renderStack = new ItemStack(AdventurersBagItems.ADVENTURERS_BAG.get());

    PlacedBagRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.25f;
    }

    @Override public ResourceLocation getTextureLocation(PlacedBag bag) {
        return net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS;
    }

    @Override public void render(PlacedBag bag, float yaw, float tick, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        pose.pushPose();
        pose.translate(0, 0.5, 0);
        pose.mulPose(Axis.YP.rotationDegrees(180 - bag.getYRot()));
        if (bag.wallHung()) pose.translate(0, 0, 0.172);
        var client = Minecraft.getInstance();
        BagClientRegistration.setRenderDye(renderStack, bag.dyeColor());
        var model = bag.dyeColor() >= 0
                ? (bag.wallHung() ? DYED_WALL_MODEL : DYED_MODEL)
                : (bag.wallHung() ? WALL_MODEL : MODEL);
        client.getItemRenderer().render(renderStack, ItemDisplayContext.NONE, false, pose, buffers,
                light, OverlayTexture.NO_OVERLAY, client.getModelManager().getModel(model));
        pose.popPose();
        super.render(bag, yaw, tick, pose, buffers, light);
    }
}
