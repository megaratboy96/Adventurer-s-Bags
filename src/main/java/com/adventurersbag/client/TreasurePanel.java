package com.adventurersbag.client;

import com.adventurersbag.treasure.TreasurePackets;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Fits the bag's existing 197 x 124 room-directory area. Never moves inventory slots. */
final class TreasurePanel {
    private final TreasurePackets.Options options;
    private final boolean containerSource;
    private int selected;
    private boolean pending;
    private String result="Chests and barrels added to this room are detected automatically.";
    TreasurePanel(TreasurePackets.Options options,boolean containerSource) {this.options=options;this.containerSource=containerSource;}
    void result(String message) {result=message;pending=false;}
    void render(GuiGraphics g,Font font,int x,int y,int mouseX,int mouseY) {
        BagScreen.drawBagPanelSurface(g, x + 2, y + 1, 197, 124);
        g.drawString(font, "Treasure", x + 8, y + 6, 0x404040, false);
        button(g,font,x+175,y+2,22,15,"X",true);
        if(options.destinations().size()>1){ // Named rooms across carried bags.
            button(g,font,x+8,y+22,19,16,"<",!pending);
            button(g,font,x+175,y+22,19,16,">",!pending);
        }
        String label=options.destinations().isEmpty()?"No Treasure Room":options.destinations().get(selected).label();
        g.drawString(font, font.plainSubstrByWidth(label, 140), x + 31, y + 26, 0x404040, false);
        boolean enabled=!pending&&!options.destinations().isEmpty();
        for(int mode=0;mode<3;mode++) {
            int bx=x+8+mode*19;
            boolean active=enabled&&(mode!=0||containerSource);
            button(g,font,bx,y+44,15,15,"",active);
            TreasureIconButton.icon(g,bx,y+44,mode,active);
        }
        button(g,font,x+179,y+44,15,15,"i",true);
        button(g, font, x + 8, y + 68, 132, 18, "Move Structure…", enabled);
        String text=options.destinations().isEmpty()?"Carry your bag. Its starter Treasure Room is available automatically.":result;
        if(mouseY>=y+44&&mouseY<y+59) {
            String tip=mouseX>=x+8&&mouseX<x+23?"Transfer to Treasure Room"
                :mouseX>=x+27&&mouseX<x+42?"Collect nearby drops"
                :mouseX>=x+46&&mouseX<x+61?"Loot nearby armor stands"
                :mouseX>=x+179&&mouseX<x+194?text:null;
            if(tip!=null)g.renderTooltip(font,font.split(Component.literal(tip),181),mouseX,mouseY);
        } else if (hit(mouseX, mouseY, x + 8, y + 68, 132, 18)) {
            g.renderTooltip(font, font.split(Component.literal("Select an area of blocks and move it into your Treasure Room."), 181), mouseX, mouseY);
        } else if(mouseX>=x+29&&mouseX<x+174&&mouseY>=y+22&&mouseY<y+38)
            g.renderTooltip(font,Component.literal(label),mouseX,mouseY);
    }
    /** Returns false only for the close control. All clicks in the panel are consumed by its host. */
    boolean click(double mx,double my,int x,int y,int button) {
        if(button!=0)return true;
        if(hit(mx,my,x+175,y+2,22,15))return false;
        if(pending||options.destinations().isEmpty())return true;
        if (hit(mx, my, x + 8, y + 68, 132, 18)) { StructureMoveSelection.start(); return true; }
        int direction=hit(mx,my,x+8,y+22,19,16)?-1:hit(mx,my,x+175,y+22,19,16)?1:0;
        if(direction!=0){selected=Math.floorMod(selected+direction,options.destinations().size());return true;}
        int mode=hit(mx,my,x+8,y+44,15,15)&&containerSource?1:hit(mx,my,x+27,y+44,15,15)?0:hit(mx,my,x+46,y+44,15,15)?2:-1;
        if(mode<0)return true;
        pending=true;result="Transporting...";
        var d=options.destinations().get(selected);
        PacketDistributor.sendToServer(new TreasurePackets.Transfer(options.menuId(),d.slot(),d.bag(),d.x(),d.z(),mode));
        return true;
    }
    private static boolean hit(double mx,double my,int x,int y,int w,int h){return mx>=x&&mx<x+w&&my>=y&&my<y+h;}
    private static void button(GuiGraphics g,Font font,int x,int y,int w,int h,String text,boolean active){
        var sprite = net.minecraft.resources.ResourceLocation.withDefaultNamespace(
                active ? "widget/button" : "widget/button_disabled");
        g.blitSprite(sprite, x, y, w, h);
        PanelText.draw(g, font, text, x + (w - font.width(text)) / 2, y + (h - 8) / 2,
                active ? 0xFFFFFFFF : 0xFFA0A0A0, false);
    }
}
