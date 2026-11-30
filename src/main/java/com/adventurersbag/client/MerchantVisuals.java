package com.adventurersbag.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;

final class MerchantVisuals {
    private MerchantVisuals() {}

    static void tab(GuiGraphics g, Font font, int x, int y, int width, int height,
                    ItemStack icon, String label, boolean selected, boolean hovered) {
        // Vanilla tab sprites have transparent centers, making their label contrast
        // depend on the world behind the shop. Use the same opaque, themed widget
        // surface and white shadowed text as the shop's other buttons.
        String sprite = selected || hovered ? "widget/button_highlighted" : "widget/button";
        g.blitSprite(net.minecraft.resources.ResourceLocation.withDefaultNamespace(sprite), x, y, width, height);
        int contentCenterY = y + height / 2;
        VanillaBagIcons.draw(g, icon, x + 3, contentCenterY - 5, 10);
        int labelOffset = height == 20 ? 18 : 15;
        g.drawString(font, font.plainSubstrByWidth(label, width - labelOffset - 2), x + labelOffset,
                contentCenterY - font.lineHeight / 2, 0xFFFFFFFF, true);
        if (selected) g.fill(x + 3, y + height - 3, x + width - 3, y + height - 2, 0xFFFFFFFF);
    }

    static void cost(GuiGraphics g, Font font, ItemStack item, int count, int x, int y) {
        g.fill(x, y, x + 18, y + 18, 0xFF373737);
        g.fill(x + 1, y + 1, x + 17, y + 17, 0xFF8B8B8B);
        g.renderItem(item, x + 1, y + 1);
        if (count > 1) g.renderItemDecorations(font, item, x + 1, y + 1, Integer.toString(count));
    }

    static void arrow(GuiGraphics g, int x, int y) {
        g.fill(x, y + 3, x + 8, y + 5, 0xFF555555);
        for (int i = 0; i < 4; i++) g.fill(x + 7 + i, y + i, x + 8 + i, y + 8 - i, 0xFF555555);
    }
}
