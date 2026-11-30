package com.adventurersbag.menu;

import com.adventurersbag.AdventurersBagMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.function.Supplier;

/** Dedicated menu type so ordinary Minecraft chests are unaffected by our screen. */
public final class AdventurersBagMenus {
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, AdventurersBagMod.MOD_ID);
    public static final Supplier<MenuType<ReadOnlyBagMenu>> BAG = MENUS.register(
            "bag", () -> new MenuType<>(ReadOnlyBagMenu::new, FeatureFlags.DEFAULT_FLAGS));
    public static final Supplier<MenuType<BagExpansionPlannerMenu>> EXPANSION_PLANNER = MENUS.register(
            "expansion_planner", () -> new MenuType<>(BagExpansionPlannerMenu::new, FeatureFlags.DEFAULT_FLAGS));
    public static final Supplier<MenuType<com.adventurersbag.crafting.BagCraftingMenu>> CRAFTING=MENUS.register(
        "crafting",()->new MenuType<>(com.adventurersbag.crafting.BagCraftingMenu::new,FeatureFlags.DEFAULT_FLAGS));
    public static final Supplier<MenuType<com.adventurersbag.crafting.BagRecyclingMenu>> RECYCLING=MENUS.register(
        "recycling",()->new MenuType<>(com.adventurersbag.crafting.BagRecyclingMenu::new,FeatureFlags.DEFAULT_FLAGS));
    public static final Supplier<MenuType<com.adventurersbag.crafting.BagRecyclingMenu>> DISENCHANTING=MENUS.register(
        "disenchanting",()->new MenuType<>((id,inventory)->new com.adventurersbag.crafting.BagRecyclingMenu(id,inventory,null,1),FeatureFlags.DEFAULT_FLAGS));
    public static final Supplier<MenuType<BagMakerMenu>> BAG_MAKER = MENUS.register(
            "bag_maker", () -> new MenuType<>(BagMakerMenu::new, FeatureFlags.DEFAULT_FLAGS));
    private AdventurersBagMenus() { }
}
