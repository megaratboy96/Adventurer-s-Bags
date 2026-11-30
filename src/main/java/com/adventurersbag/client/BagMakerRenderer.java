package com.adventurersbag.client;

import com.adventurersbag.entity.BagMaker;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.resources.ResourceLocation;

final class BagMakerRenderer extends LivingEntityRenderer<BagMaker, PlayerModel<BagMaker>> {
    private static final ResourceLocation SKIN =
            ResourceLocation.fromNamespaceAndPath("adventurersbag", "textures/entity/bag_maker.png");

    BagMakerRenderer(EntityRendererProvider.Context context) {
        super(context, new PlayerModel<>(context.bakeLayer(ModelLayers.PLAYER), false), 0.5f);
        addLayer(new WornBagLayer<>(this, maker -> true));
    }

    @Override
    public ResourceLocation getTextureLocation(BagMaker maker) {
        return SKIN;
    }
}
