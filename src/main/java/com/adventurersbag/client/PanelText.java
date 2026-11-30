package com.adventurersbag.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;

/** Keeps text legible on panels whose fill colors are drawn by this mod. */
final class PanelText {
    private PanelText() {}

    static void draw(GuiGraphics graphics, Font font, String text, int x, int y, int color, boolean shadow) {
        draw(graphics, font, Component.literal(text).getVisualOrderText(), x, y, color, shadow);
    }

    static void draw(GuiGraphics graphics, Font font, FormattedCharSequence text, int x, int y,
                     int color, boolean shadow) {
        // Some themes recolor Font's default color independently of custom fills.
        var panelColor = TextColor.fromRgb(color & 0xFFFFFF);
        FormattedCharSequence styled = sink -> text.accept((index, style, codePoint) ->
                sink.accept(index, style.getColor() == null ? style.withColor(panelColor) : style, codePoint));
        graphics.drawString(font, styled, x, y, 0xFFFFFFFF, shadow);
    }
}
