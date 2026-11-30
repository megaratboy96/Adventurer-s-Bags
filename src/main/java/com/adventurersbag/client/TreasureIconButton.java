package com.adventurersbag.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** Treasure transfer control with a hover description. */
final class TreasureIconButton extends Button {
    private static final net.minecraft.resources.ResourceLocation COLLECT_ARROW=net.minecraft.resources.ResourceLocation.withDefaultNamespace("transferable_list/move_down");
    static final int DEFAULT_SIZE = 15;
    static final int COMPACT_SIZE = 12;

    private final boolean fluid;

    TreasureIconButton(int x, int y, int size, OnPress action) {
        this(x, y, size, false, action);
    }

    TreasureIconButton(int x, int y, int size, boolean fluid, OnPress action) {
        super(x, y, size, size, Component.empty(), action, DEFAULT_NARRATION);
        this.fluid = fluid;
        setTooltip(fluid ? Tooltip.create(Component.literal(com.adventurersbag.compat.MeService.installed()
                ? "Transfer Fluids\nSends fluid to linked ME storage or tanks in your Treasure Room."
                : "Transfer Fluids\nSends fluid to tanks in your Treasure Room.")) : transferTooltip());
    }

    static Tooltip transferTooltip() {
        return Tooltip.create(Component.literal("Transfer to Treasure Room\nLeft-click: send all storage slots"
                + "\nRight-click: choose one slot\nUses the first eligible owned bag."));
    }
    @Override protected void renderWidget(GuiGraphics graphics,int mx,int my,float tick) {
        super.renderWidget(graphics,mx,my,tick);
        if (fluid) {
            VanillaBagIcons.draw(graphics, VanillaBagIcons.WATER_BUCKET, getX() + 2, getY() + 2, getWidth() - 4);
        } else if (getWidth() == COMPACT_SIZE) {
            VanillaBagIcons.draw(graphics, VanillaBagIcons.GOLD, getX() + 2, getY() + 2, 8);
        } else {
            icon(graphics,getX(),getY(),0,active);
        }
    }
    static void icon(GuiGraphics g,int x,int y,int mode,boolean active) {
        var item=mode==2?VanillaBagIcons.STAND:mode==1?VanillaBagIcons.COLLECT:VanillaBagIcons.GOLD;
        VanillaBagIcons.draw(g,item,x+1,y+1,13);
        if(mode==1){
            g.pose().pushPose();g.pose().translate(0,0,250);
            g.blitSprite(COLLECT_ARROW,x+8,y+1,6,6);g.pose().popPose();
        }
        if(!active){g.pose().pushPose();g.pose().translate(0,0,251);g.fill(x+1,y+1,x+14,y+14,0x77909090);g.pose().popPose();}
    }
}
