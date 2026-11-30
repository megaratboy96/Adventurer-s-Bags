package com.adventurersbag.item;

import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.block.BagMakerBed;
import com.adventurersbag.dimension.GrayLandBlocks;
import com.adventurersbag.entity.BagMaker;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Consumer;

/** Registers the mod's items. */
public final class AdventurersBagItems {

    public static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(AdventurersBagMod.MOD_ID);

    public static final DeferredItem<BagItem> ADVENTURERS_BAG = ITEMS.registerItem(
            "adventurers_bag",
            BagItem::new,
            named("item.adventurersbag.adventurers_bag", "Adventurer's Bag").stacksTo(1).fireResistant()
    );

    public static final DeferredItem<BlockItem> BAG_MAKER_BED = ITEMS.register("bag_maker_bed",
            () -> new BlockItem(BagMakerBed.BLOCK.get(),
                    named("block.adventurersbag.bag_maker_bed", "Bag Maker's Bed").stacksTo(1)));
    public static final DeferredItem<BlockItem> GRAY_LAND = ITEMS.registerSimpleBlockItem(GrayLandBlocks.GRAY_LAND,
            named("block.adventurersbag.the_gray_land", "The Gray Land"));
    public static final DeferredItem<BlockItem> THE_WALL = ITEMS.registerSimpleBlockItem(GrayLandBlocks.THE_WALL,
            named("block.adventurersbag.the_wall", "The Wall"));
    public static final DeferredItem<DeferredSpawnEggItem> BAG_MAKER_SPAWN_EGG = ITEMS.register("bag_maker_spawn_egg",
            () -> new DeferredSpawnEggItem(BagMaker.TYPE, 0x6A422C, 0xE4BA6A,
                    named("item.adventurersbag.bag_maker_spawn_egg", "Bag Maker Spawn Egg")));

    private static Item.Properties named(String key, String fallback) {
        return new Item.Properties().component(DataComponents.ITEM_NAME, Component.translatableWithFallback(key, fallback));
    }

    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, AdventurersBagMod.MOD_ID);

    static {
        TABS.register("adventurers_bag", () -> CreativeModeTab.builder()
                .title(Component.translatable("mod.adventurersbag.name"))
                .icon(() -> ADVENTURERS_BAG.get().getDefaultInstance())
                .displayItems((parameters, output) -> {
                    output.accept(ADVENTURERS_BAG.get());
                    addDisplayBags(stack -> output.accept(stack));
                    output.accept(BAG_MAKER_SPAWN_EGG.get());
                    output.accept(BAG_MAKER_BED.get());
                    output.accept(GRAY_LAND.get());
                    output.accept(THE_WALL.get());
                })
                .build());
    }

    public static void addCreativeItems(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CreativeModeTabs.TOOLS_AND_UTILITIES)) {
            event.accept(ADVENTURERS_BAG.get());
            addDisplayBags(stack -> event.accept(stack));
        }
    }

    private static void addDisplayBags(Consumer<ItemStack> output) {
        output.accept(BagItem.decoration(null));
        for (DyeColor color : DyeColor.values()) output.accept(BagItem.decoration(color));
    }

    private AdventurersBagItems() { }
}
