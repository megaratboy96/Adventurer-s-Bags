package com.adventurersbag.client;

import com.adventurersbag.crafting.*;
import com.adventurersbag.compat.MePackets;
import net.minecraft.world.inventory.Slot;
import static com.adventurersbag.crafting.BagRecyclingMenu.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

/** Recycling modes use the same drawer and inventory origin as crafting. */
public final class BagRecyclingScreen extends AbstractContainerScreen<BagRecyclingMenu> {
    private static final ResourceLocation TEXTURE=ResourceLocation.fromNamespaceAndPath("adventurersbag","textures/gui/bag_inventory.png");
    private boolean dragging;
    private static final int PROCESS_X=251, ACTION_Y=42;
    private static final int PREVIOUS_X=211, NEXT_X=249, CHOICE_Y=119;
    public BagRecyclingScreen(BagRecyclingMenu menu,Inventory inventory,Component title){super(menu,inventory,title);imageWidth=BagScreen.CRAFTING_WIDTH;imageHeight=222;inventoryLabelY=128;}
    @Override protected void init() {
        super.init();
        leftPos = BagScreen.inventoryLeft(width, imageWidth);
    }

    @Override public int getXSize() { return BagScreen.BAG_PANEL_WIDTH; }

    private boolean hit(double mx,double my,int x,int y,int w,int h){return mx>=leftPos+x&&mx<leftPos+x+w&&my>=topPos+y&&my<topPos+y+h;}
    private void action(int action){if(minecraft!=null&&minecraft.gameMode!=null)minecraft.gameMode.handleInventoryButtonClick(menu.containerId,action);}
    private void request(int action, boolean returnToBagItems) {
        if (menu.getCarried().isEmpty()) PacketDistributor.sendToServer(
                new CraftingPackets.Request(menu.containerId,action,"",returnToBagItems));
    }
    private void scrollTo(double y){int row=(int)Math.round(Math.max(0,Math.min(1,(y-topPos-19-11.5)/81))*menu.maxRow());action(BagRecyclingMenu.SCROLL_TO+row);}
    @Override public boolean mouseClicked(double mx,double my,int button){
        int tab = BagScreen.navigationTabAt(mx - leftPos, my - topPos);
        if (tab >= 0) {
            if (button == 0) request(tab == 2 ? 6 : tab == 3 ? 7 : 2, tab == 0);
            return true;
        }
        int output=outputAt(mx,my,10);
        if(menu.mode()==0 && output>=0 && (button==0||button==1)) {
            if(minecraft!=null&&minecraft.gameMode!=null)
                minecraft.gameMode.handleInventoryMouseClick(menu.containerId,output+1,button,
                    hasShiftDown()?net.minecraft.world.inventory.ClickType.QUICK_MOVE:net.minecraft.world.inventory.ClickType.PICKUP,minecraft.player);
            return true;
        }
        if (button == 0) {
            if (hit(mx,my,181,19,7,104)){dragging=true;scrollTo(my);return true;}
            if (hit(mx,my,BagScreen.WORKBENCH_MODE_X,BagScreen.WORKBENCH_MODE_Y,15,15)){request(WorkbenchModes.nextAction(menu.mode()+1),false);return true;}
            if (hit(mx,my,PROCESS_X,ACTION_Y,15,15)){action(menu.mode()==0?OUTPUT_TARGET:PROCESS);return true;}
            if (menu.mode()==0 && menu.recipeCount()>1 && hit(mx,my,PREVIOUS_X,CHOICE_Y,15,15)){action(PREVIOUS);return true;}
            if (menu.mode()==0 && menu.recipeCount()>1 && hit(mx,my,NEXT_X,CHOICE_Y,15,15)){action(NEXT);return true;}
        }
        return super.mouseClicked(mx,my,button);
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy){if(dragging&&button==0){scrollTo(y);return true;}return super.mouseDragged(x,y,button,dx,dy);}
    @Override public boolean mouseReleased(double x,double y,int button){if(dragging){dragging=false;return true;}return super.mouseReleased(x,y,button);}
    @Override public boolean mouseScrolled(double x,double y,double sx,double sy){if(hit(x,y,0,18,195,107)&&sy!=0){action(sy>0?BagRecyclingMenu.SCROLL_UP:BagRecyclingMenu.SCROLL_DOWN);return true;}return super.mouseScrolled(x,y,sx,sy);}
    private void control(GuiGraphics g,int x,int y,int icon){CraftingControlIcons.draw(g,leftPos+x,topPos+y,icon,false);}
    private void well(GuiGraphics g,int x,int y) {
        BagScreen.drawWorkbenchWell(g, leftPos + x, topPos + y);
    }

    private int outputAt(double mx, double my, int count) {
        for (int i = 0; i < count; i++) {
            if (hit(mx,my,outputX(menu.mode(), i),outputY(menu.mode(), i),16,16)) return i;
        }
        return -1;
    }

    @Override protected void renderBg(GuiGraphics g,float tick,int mx,int my) {
        g.blit(TEXTURE,leftPos,topPos,0,0,202,222);
        String name = menu.isMeView() ? "ME Network" : font.plainSubstrByWidth(title.getString(), 166);
        g.drawString(font, name,leftPos+7,topPos+6, 0x404040, false);
        BagScreen.drawNavigationTabs(g,leftPos,topPos,4);
        int thumb=topPos+19+(menu.maxRow()==0?0:(int)Math.round(81.0*menu.firstRow()/menu.maxRow()));
        BagScreen.drawScrollbar(g, leftPos + 181, topPos + 19, 104, thumb, 23);
        BagScreen.drawWorkbenchPanel(g, this);
        String modeTitle = menu.mode() == 0 ? "Uncraft" : "Disenchant";
        g.pose().pushPose();
        g.pose().translate(leftPos + 205, topPos + 26, 0);
        float titleScale = Math.min(1f, 44f / font.width(modeTitle));
        g.pose().scale(titleScale, titleScale, 1f);
        g.drawString(font, modeTitle, 0, 0, 0x404040, false);
        g.pose().popPose();
        control(g,BagScreen.WORKBENCH_MODE_X,BagScreen.WORKBENCH_MODE_Y,WorkbenchModes.icon(WorkbenchModes.nextAction(menu.mode()+1)));
        well(g, INPUT_X, INPUT_Y);
        if(menu.showsBookSlot())well(g,211,INPUT_Y);
        if(menu.mode()==0)CraftingControlIcons.outputDirection(g,leftPos+PROCESS_X,topPos+ACTION_Y,menu.outputToStorage());
        else control(g,PROCESS_X,ACTION_Y,16);
        int wells = menu.mode()==1 ? 2 : 9;
        for (int i=0;i<wells;i++) well(g,outputX(menu.mode(),i),outputY(menu.mode(),i));
        if (menu.mode()==0 && (!menu.preview(9).isEmpty() || menu.getSlot(10).hasItem())) well(g,EXTRA_X,EXTRA_Y);
        if (menu.mode()==0 && menu.recipeCount()>1) {
            control(g,PREVIOUS_X,CHOICE_Y,8);
            control(g,NEXT_X,CHOICE_Y,9);
        }
    }

    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {
        g.drawString(font, "Your Inventory",8,128, 0x404040, false);
    }

    private long storedCount(net.minecraft.world.inventory.Slot slot) {
        return menu.isMeView() ? MePackets.count(menu.containerId, slot.index - BAG_START, slot.getItem())
                : menu.expandedStoredCount(slot.index);
    }

    @Override protected void renderSlot(GuiGraphics graphics, Slot slot) {
        long count = storedCount(slot);
        if (slot.hasItem() && (menu.isMeView() ? slot.index >= BAG_START && slot.index < BAG_START + 54 : count > slot.getItem().getMaxStackSize())) {
            BagScreen.drawExpandedSlot(graphics, font, slot, imageWidth, count, menu.isMeView());
        } else super.renderSlot(graphics, slot);
    }

    @Override protected void renderTooltip(GuiGraphics graphics, int x, int y) {
        if (hoveredSlot != null && hoveredSlot.hasItem() && menu.getCarried().isEmpty()) {
            var stack = hoveredSlot.getItem();
            long count = storedCount(hoveredSlot);
            if (menu.isMeView() ? count > 0 : count > stack.getMaxStackSize()) {
                var lines = new java.util.ArrayList<>(getTooltipFromItem(minecraft, stack));
                lines.add(Component.literal("Stored: " + java.text.NumberFormat.getIntegerInstance().format(count)));
                graphics.renderTooltip(font, lines, stack.getTooltipImage(), stack, x, y);
                return;
            }
        }
        super.renderTooltip(graphics, x, y);
    }

    @Override public void render(GuiGraphics g,int mx,int my,float tick) {
        super.render(g,mx,my,tick);
        boolean showingPreview = menu.mode()==0;
        for (int i=0;showingPreview && i<10;i++) {
            var stack=menu.preview(i);if(stack.isEmpty()||menu.getSlot(i+1).hasItem())continue;
            int x=leftPos+outputX(0,i), y=topPos+outputY(0,i);
            g.renderItem(stack,x,y);g.renderItemDecorations(font,stack,x,y);

        }
        int output = outputAt(mx,my,menu.mode()==0?10:2);
        if (showingPreview && output >= 0 && !menu.preview(output).isEmpty()) {
            var lines=new java.util.ArrayList<>(getTooltipFromItem(minecraft,menu.getSlot(output+1).hasItem()?menu.getSlot(output+1).getItem():menu.preview(output)));
            lines.add(Component.literal(menu.outputToMe() ? "Click: send one batch to the ME Network" : "Click: take recovered materials"));
            if(menu.consumed()>0)lines.add(Component.literal("Uses "+menu.consumed()+" input items per recipe"));
            lines.add(Component.literal("Shift-click: uncraft all to " + menu.outputDestination()));
            g.renderTooltip(font,lines,java.util.Optional.empty(),mx,my);
            return;
        }
        renderTooltip(g,mx,my);
        int tab = BagScreen.navigationTabAt(mx - leftPos, my - topPos);
        String tip = switch (tab) {
            case 0 -> "Bag inventory";
            case 2 -> "Rooms";
            case 3 -> "Treasure";
            case 4 -> "Close workbench";
            default -> null;
        };
        if (tip == null) {
            String message=CraftingPackets.message(menu.containerId);
            tip = hit(mx,my,BagScreen.WORKBENCH_MODE_X,BagScreen.WORKBENCH_MODE_Y,15,15) ? WorkbenchModes.tooltip(WorkbenchModes.nextAction(menu.mode()+1))
                : hit(mx,my,PROCESS_X,ACTION_Y,15,15) ? (menu.mode()==0?"Output destination: "+menu.outputDestination()+" (click to change)":"Extract enchantments · enchanted books yield one enchantment at a time")
                        + (message.startsWith("Crafting uses") ? "" : "\n" + message)
                : menu.mode()==0 && menu.recipeCount()>1 && hit(mx,my,PREVIOUS_X,CHOICE_Y,15,15) ? "Previous recipe or ingredient choice"
                : menu.mode()==0 && menu.recipeCount()>1 && hit(mx,my,NEXT_X,CHOICE_Y,15,15) ? "Next recipe or ingredient choice"
                : menu.showsBookSlot() && hit(mx,my,211,INPUT_Y,16,16) ? "Ordinary book slot"
                : hit(mx,my,INPUT_X,INPUT_Y,16,16) && !menu.getSlot(0).hasItem() ? "Input item" : null;
        }
        if(tip!=null)g.renderTooltip(font,font.split(Component.literal(tip),220),mx,my);
    }
}
