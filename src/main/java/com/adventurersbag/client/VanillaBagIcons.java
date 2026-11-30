package com.adventurersbag.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Cached vanilla item renders: resource-pack aware, with no generated icon textures. */
final class VanillaBagIcons {
    private VanillaBagIcons(){}
    static final ItemStack BAG=new ItemStack(com.adventurersbag.item.AdventurersBagItems.ADVENTURERS_BAG.get());
    static final ItemStack WATER_BUCKET=new ItemStack(Items.WATER_BUCKET);
    static final ItemStack GOLD=new ItemStack(Items.GOLD_INGOT);
    static final ItemStack STAND=new ItemStack(Items.ARMOR_STAND);
    static final ItemStack COLLECT=new ItemStack(Items.HOPPER);
    static final ItemStack TAG=new ItemStack(Items.NAME_TAG);
    static final ItemStack CHEST=new ItemStack(Items.CHEST);
    static final ItemStack RECOVERY=new ItemStack(Items.BUNDLE);
    static final ItemStack NETWORK = net.minecraft.core.registries.BuiltInRegistries.ITEM
            .getOptional(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("ae2", "item_storage_cell_256k"))
            .orElse(Items.ENDER_CHEST).getDefaultInstance();
    static final ItemStack ROOMS=new ItemStack(Items.FILLED_MAP);
    static final ItemStack CRAFTING=new ItemStack(Items.CRAFTING_TABLE);
    static final ItemStack DOOR=new ItemStack(Items.OAK_DOOR);
    static void draw(GuiGraphics graphics,ItemStack item,int x,int y,int size){
        graphics.pose().pushPose();
        graphics.pose().translate(x,y,0);
        float scale=size/16.0F;
        graphics.pose().scale(scale,scale,1);
        graphics.renderItem(item,0,0);
        graphics.pose().popPose();
    }
}
