package com.adventurersbag.client;

import com.adventurersbag.treasure.TreasurePackets;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** Container shortcut uses the same compact bag frame and controls as the integrated Treasure tab. */
public final class TreasureScreen extends Screen {
    private static final ResourceLocation TEXTURE=ResourceLocation.fromNamespaceAndPath("adventurersbag","textures/gui/bag_inventory.png");
    private final Screen parent;
    private final int menuId;
    private final TreasurePanel panel;
    public TreasureScreen(Screen parent,TreasurePackets.Options options,boolean containerSource){
        super(Component.literal("Treasure"));this.parent=parent;menuId=options.menuId();panel=new TreasurePanel(options,containerSource);
    }
    public void result(String message){panel.result(message);}
    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float tick){
        int x=(width-202)/2,y=(height-127)/2;
        g.fill(0,0,width,height,0x88000000);
        g.flush();g.pose().pushPose();g.pose().translate(0,0,350);
        // Compact destination picker; no fake inventory slots or text over player inventory.
        g.fill(x,y,x+202,y+127,0xFF373737);
        panel.render(g,font,x,y,mouseX,mouseY);
        g.flush();g.pose().popPose();
    }
    @Override public boolean mouseClicked(double mx,double my,int button){
        if(!panel.click(mx,my,(width-202)/2,(height-127)/2,button))onClose();return true;
    }
    @Override public void tick(){if(minecraft.player==null||minecraft.player.containerMenu.containerId!=menuId)minecraft.setScreen(null);}
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
