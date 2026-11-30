package com.adventurersbag.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Vanilla item and GUI sprites inside the existing compact workbench buttons. */
final class CraftingControlIcons {
    private CraftingControlIcons(){}
    private static final ItemStack PLAYER=new ItemStack(Items.PLAYER_HEAD);
    private static final ItemStack HOPPER=new ItemStack(Items.HOPPER);
    private static final ItemStack STOCK=new ItemStack(Items.COBBLESTONE);
    private static final ItemStack BRUSH=new ItemStack(Items.BRUSH);
    private static final ItemStack DETAILS=new ItemStack(Items.WRITABLE_BOOK);
    private static final ItemStack CHAIN=new ItemStack(Items.CHAIN);
    private static final ItemStack PICKAXE=new ItemStack(Items.IRON_PICKAXE);
    private static final ItemStack GRINDSTONE=new ItemStack(Items.GRINDSTONE);
    private static final ResourceLocation PREVIOUS=ResourceLocation.withDefaultNamespace("recipe_book/page_backward");
    private static final ResourceLocation NEXT=ResourceLocation.withDefaultNamespace("recipe_book/page_forward");
    private static final ResourceLocation FILL_ARROW=ResourceLocation.withDefaultNamespace("transferable_list/move_down");
    private static final ResourceLocation CHECK=ResourceLocation.withDefaultNamespace("icon/checkmark");

    static void draw(GuiGraphics g,int x,int y,int kind,boolean selected){
        frame(g,x,y,selected);
        switch(kind){
            case 0->item(g,VanillaBagIcons.BAG,x,y);
            case 1->item(g,PLAYER,x,y);
            case 2->{
                item(g,HOPPER,x,y);
                if(selected)overlay(g,CHECK,x+8,y+8,6,5);
            }
            case 3,4->stock(g,x,y,kind==4?"64":"1");
            case 5->item(g,BRUSH,x,y);
            case 6->{
                item(g,VanillaBagIcons.CHEST,x,y);
                overlay(g,FILL_ARROW,x+8,y+1,6,6);
            }
            case 7->item(g,DETAILS,x,y);
            case 8->g.blitSprite(PREVIOUS,x+2,y+2,11,11);
            case 9->g.blitSprite(NEXT,x+2,y+2,11,11);
            case 10->item(g,VanillaBagIcons.BAG,x,y);
            case 11,12->{
                item(g,CHAIN,x,y);
                if(kind==12){g.fill(x+4,y+4,x+11,y+6,0xFFB95B53);g.fill(x+6,y+2,x+8,y+11,0xFFB95B53);}
            }
            case 13->item(g,PICKAXE,x,y);
            case 14->item(g,GRINDSTONE,x,y);
            case 15->item(g,VanillaBagIcons.CRAFTING,x,y);
            case 16->g.blitSprite(CHECK,x+3,y+3,9,8);
            default->throw new IllegalArgumentException("Unknown crafting icon: "+kind);
        }
    }
    private static final String[] LEFT_ARROW = {
            "....#....", "...##....", "..###....", ".########", "#########",
            ".########", "..###....", "...##....", "....#...."};
    private static final String[] DOWN_ARROW = {
            "...###...", "...###...", "...###...", "...###...", "#########",
            ".#######.", "..#####..", "...###...", "....#...."};
    private static final String[] REFILL_ARROW = {
            "..#...", "..##..", "######", "..##..", "..#..."};
    private static final String[] NO_REFILL = {
            "##.......", ".##......", "..##.....", "...##....", "....##...",
            ".....##..", "......##.", ".......##"};
    private static final int OUTLINE = 0xFF202020;
    private static final int IVORY = 0xFFFFF4D6;
    private static final int GOLD = 0xFFFFCC55;

    static void outputDirection(GuiGraphics g, int x, int y, boolean toBag) {
        frame(g, x, y, false);
        glyph(g, x + 3, y + 3, toBag ? LEFT_ARROW : DOWN_ARROW, toBag ? GOLD : IVORY);
    }

    static void autoRefill(GuiGraphics g, int x, int y, boolean enabled) {
        frame(g, x, y, enabled);
        // Crisp light grid lines on a dark outline stay legible on both themes.
        g.fill(x + 5, y + 2, x + 14, y + 12, OUTLINE);
        for (int i = 0; i <= 3; i++) {
            g.fill(x + 6 + i * 2, y + 3, x + 7 + i * 2, y + 10, IVORY);
            g.fill(x + 6, y + 3 + i * 2, x + 13, y + 4 + i * 2, IVORY);
        }
        glyph(g, x + 2, y + (enabled ? 6 : 3), enabled ? REFILL_ARROW : NO_REFILL, enabled ? GOLD : 0xFFFF7770);
    }

    private static void glyph(GuiGraphics g, int x, int y, String[] mask, int color) {
        // Outline first, then fill: no pale arrow disappears into a light button.
        for (int row = 0; row < mask.length; row++) {
            for (int col = 0; col < mask[row].length(); col++) {
                if (mask[row].charAt(col) == '#') g.fill(x + col - 1, y + row - 1, x + col + 2, y + row + 2, OUTLINE);
            }
        }
        for (int row = 0; row < mask.length; row++) {
            for (int col = 0; col < mask[row].length(); col++) {
                if (mask[row].charAt(col) == '#') g.fill(x + col, y + row, x + col + 1, y + row + 1, color);
            }
        }
    }

    private static void item(GuiGraphics g,ItemStack item,int x,int y){VanillaBagIcons.draw(g,item,x+1,y+1,13);}
    private static void overlay(GuiGraphics g,ResourceLocation sprite,int x,int y,int width,int height){
        // Item models render above flat GUI quads. Put badges above their model depth too.
        g.pose().pushPose();g.pose().translate(0,0,250);g.blitSprite(sprite,x,y,width,height);g.pose().popPose();
    }
    private static void stock(GuiGraphics g,int x,int y,String count){
        g.pose().pushPose();g.pose().translate(x+1,y+1,0);g.pose().scale(13/16.0F,13/16.0F,1);
        g.renderItem(STOCK,0,0);g.renderItemDecorations(Minecraft.getInstance().font,STOCK,0,0,count);g.pose().popPose();
    }
    private static void frame(GuiGraphics g,int x,int y,boolean selected){
        BagScreen.drawRaisedPanel(g, x, y, 15, 15);
        if(selected)g.fill(x+3,y+13,x+12,y+14,0xFFD8A34D);
    }
}
