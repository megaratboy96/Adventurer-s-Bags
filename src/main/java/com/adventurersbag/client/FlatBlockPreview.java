package com.adventurersbag.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Top-face sprites from the active vanilla/mod/resource-pack block models. */
final class FlatBlockPreview {
    private FlatBlockPreview() {}
    record Tile(TextureAtlasSprite sprite, int tint, int background) {
        void draw(GuiGraphics graphics, int x, int y, int size) {
            graphics.fill(x, y, x + size, y + size, background);
            if (sprite != null) graphics.blit(x, y, 0, size, size, sprite,
                    ((tint >> 16) & 255) / 255f, ((tint >> 8) & 255) / 255f, (tint & 255) / 255f, 1f);
        }
    }

    static Tile resolve(BlockState state) {
        if (state.isAir()) return null;
        int color = state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col;
        int background = 0xFF000000 | (color == 0 ? 0x666666 : color);
        try {
            var client = Minecraft.getInstance();
            var model = client.getBlockRenderer().getBlockModel(state);
            var random = RandomSource.create(0);
            var quads = model.getQuads(state, Direction.UP, random,
                    net.neoforged.neoforge.client.model.data.ModelData.EMPTY, null);
            var top = quads.isEmpty() ? null : quads.getFirst();
            if (top == null) {
                for (var quad : model.getQuads(state, null, RandomSource.create(0),
                        net.neoforged.neoforge.client.model.data.ModelData.EMPTY, null)) {
                    if (quad.getDirection() == Direction.UP) { top = quad; break; }
                }
            }
            var sprite = top == null ? model.getParticleIcon(net.neoforged.neoforge.client.model.data.ModelData.EMPTY) : top.getSprite();
            if (sprite.contents().name().equals(MissingTextureAtlasSprite.getLocation())) sprite = null;
            int tint = top != null && top.isTinted() ? client.getBlockColors().getColor(state, null, null, top.getTintIndex()) : 0xFFFFFF;
            return new Tile(sprite, tint < 0 ? 0xFFFFFF : tint, background);
        } catch (RuntimeException failure) {
            // Models that require live block-entity data still get a flat map-color tile.
            return new Tile(null, 0xFFFFFF, background);
        }
    }
}
