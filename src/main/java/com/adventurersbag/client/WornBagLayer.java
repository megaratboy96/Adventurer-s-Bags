package com.adventurersbag.client;

import com.adventurersbag.item.AdventurersBagItems;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.function.Predicate;

final class WornBagLayer<T extends LivingEntity> extends RenderLayer<T, PlayerModel<T>> {
    static final ModelResourceLocation POUCH_MODEL = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath("adventurersbag", "item/worn_pouch"));

    static final ModelResourceLocation DYED_POUCH_MODEL = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath("adventurersbag", "item/worn_pouch_dyed"));
    private static final ResourceLocation DYED_STRAP_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("adventurersbag", "textures/entity/worn_bag_neutral.png");

    private static final ResourceLocation STRAP_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("adventurersbag", "textures/entity/worn_bag.png");

    private static final Panel[] STRAP = {
            // The front and back straps meet over the shoulder and at the outer hip.
            new Panel(-0.55f, -1.7f, -2.77f, 0.45f, 12.9f, -2.42f, 16, 0, 24, 8, -0.05f, 5.6f, -39),
            new Panel(-0.55f, -1.7f, 2.42f, 0.45f, 12.9f, 2.77f, 16, 0, 24, 8, -0.05f, 5.6f, -39),
            new Panel(-4.9f, -0.25f, -2.77f, -3.9f, 0.12f, 2.77f, 16, 0, 24, 8, 0, 0, 0),
            new Panel(4.3f, 11.05f, -2.76f, 5.35f, 11.6f, 2.76f, 16, 0, 24, 8, 0, 0, 0)
    };
    private static final int[][] FACES = {
            {1, 0, 3, 2}, {4, 5, 6, 7}, {0, 4, 7, 3},
            {5, 1, 2, 6}, {0, 1, 5, 4}, {3, 7, 6, 2}
    };
    private static final Vector3f[] NORMALS = {
            new Vector3f(0, 0, -1), new Vector3f(0, 0, 1),
            new Vector3f(-1, 0, 0), new Vector3f(1, 0, 0),
            new Vector3f(0, -1, 0), new Vector3f(0, 1, 0)
    };

    private final ItemStack bag;
    private final Predicate<T> wearsBag;

    WornBagLayer(RenderLayerParent<T, PlayerModel<T>> renderer, Predicate<T> wearsBag) {
        super(renderer);
        this.wearsBag = wearsBag;
        bag = new ItemStack(AdventurersBagItems.ADVENTURERS_BAG.get());
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, T wearer,
                       float swing, float swingAmount, float partialTick, float age, float yaw, float pitch) {
        if (wearer.isSpectator() || wearer.isInvisible() || !wearsBag.test(wearer)) return;
        pose.pushPose();
        getParentModel().body.translateAndRotate(pose);
        pose.scale(1 / 16f, 1 / 16f, 1 / 16f);
        int dye = wearer instanceof net.minecraft.world.entity.player.Player player
                ? com.adventurersbag.equipment.ShoulderBag.wornColor(player) : -1;
        var buffer = buffers.getBuffer(RenderType.entityCutoutNoCull(dye < 0 ? STRAP_TEXTURE : DYED_STRAP_TEXTURE));
        int color = BagClientRegistration.bagTint(dye);
        for (var part : STRAP) part.draw(pose, buffer, light, color);
        BagClientRegistration.setRenderDye(bag, dye);

        // Hang the pouch beneath the strap, with its flap facing out from the hip.
        pose.translate(5.4, 12.45, 0.05);
        pose.mulPose(Axis.YP.rotationDegrees(-72));
        pose.mulPose(Axis.ZP.rotationDegrees(180));
        pose.scale(8.4f, 8.4f, 31f);
        var client = Minecraft.getInstance();
        client.getItemRenderer().render(bag, ItemDisplayContext.NONE, false, pose, buffers,
                light, OverlayTexture.NO_OVERLAY, client.getModelManager().getModel(dye < 0 ? POUCH_MODEL : DYED_POUCH_MODEL));
        pose.popPose();
    }

    private record Panel(float x0, float y0, float z0, float x1, float y1, float z1,
                         float u0, float v0, float u1, float v1, float pivotX, float pivotY, float roll) {
        void draw(PoseStack pose, VertexConsumer buffer, int light, int color) {
            pose.pushPose();
            pose.translate(pivotX, pivotY, 0);
            pose.mulPose(Axis.ZP.rotationDegrees(roll));
            pose.translate(-pivotX, -pivotY, 0);
            var transform = pose.last();
            Matrix4f matrix = transform.pose();
            for (int face = 0; face < FACES.length; face++) {
                var normal = NORMALS[face];
                for (int i = 0; i < 4; i++) {
                    int corner = FACES[face][i];
                    float x = corner == 0 || corner == 3 || corner == 4 || corner == 7 ? x0 : x1;
                    float y = corner == 0 || corner == 1 || corner == 4 || corner == 5 ? y0 : y1;
                    float z = corner < 4 ? z0 : z1;
                    float u = (i == 0 || i == 3 ? u0 : u1) / 32;
                    float v = (i < 2 ? v0 : v1) / 32;
                    buffer.addVertex(matrix, x, y, z).setColor(color).setUv(u, v)
                            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                            .setNormal(transform, normal.x, normal.y, normal.z);
                }
            }
            pose.popPose();
        }
    }
}
