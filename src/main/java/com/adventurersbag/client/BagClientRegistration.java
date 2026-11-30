package com.adventurersbag.client;

import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.menu.AdventurersBagMenus;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/** Loads only on physical Minecraft clients, never dedicated servers. */
@EventBusSubscriber(modid = AdventurersBagMod.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class BagClientRegistration {
    private BagClientRegistration() { }
    @SubscribeEvent
    public static void registerKeys(net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent event) {
        ShoulderBagControls.registerKeys(event);
        StructureMoveSelection.registerKeys(event);
    }

    @SubscribeEvent
    public static void itemColors(net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Item event) {
        event.register((stack, layer) -> layer == 0 ? bagTint(com.adventurersbag.item.BagItem.dyeRgb(stack)) : -1,
                com.adventurersbag.item.AdventurersBagItems.ADVENTURERS_BAG.get());
    }

    static int bagTint(int rgb) {
        if (rgb < 0) return -1;
        if (rgb == (net.minecraft.world.item.DyeColor.GRAY.getTextureDiffuseColor() & 0xFFFFFF)) rgb = 0x72767A;
        if (rgb == (net.minecraft.world.item.DyeColor.LIGHT_GRAY.getTextureDiffuseColor() & 0xFFFFFF)) rgb = 0xBFC2C5;
        if (rgb == (net.minecraft.world.item.DyeColor.RED.getTextureDiffuseColor() & 0xFFFFFF)) rgb = 0xED3737;
        if (rgb == (net.minecraft.world.item.DyeColor.ORANGE.getTextureDiffuseColor() & 0xFFFFFF)) rgb = 0xFF7020;
        return 0xFF000000 | rgb;
    }

    static void setRenderDye(net.minecraft.world.item.ItemStack stack, int rgb) {
        var component = net.minecraft.core.component.DataComponents.DYED_COLOR;
        if (rgb < 0) stack.remove(component);
        else stack.set(component, new net.minecraft.world.item.component.DyedItemColor(rgb, false));
    }

    @SubscribeEvent
    public static void itemProperties(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent event) {
        event.enqueueWork(() -> net.minecraft.client.renderer.item.ItemProperties.register(
                com.adventurersbag.item.AdventurersBagItems.ADVENTURERS_BAG.get(),
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("adventurersbag", "dyed"),
                (stack, level, entity, seed) -> com.adventurersbag.item.BagItem.dyeRgb(stack) >= 0 ? 1 : 0));
        event.enqueueWork(() -> net.minecraft.client.renderer.item.ItemProperties.register(
                com.adventurersbag.item.AdventurersBagItems.ADVENTURERS_BAG.get(),
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("adventurersbag", "open"),
                (stack, level, entity, seed) -> {
                    var client = net.minecraft.client.Minecraft.getInstance();
                    if (!(client.screen instanceof BagScreen screen)) return 0;
                    return com.adventurersbag.network.BagUiPackets.ClientState.isOpenBag(
                            screen.getMenu().containerId, com.adventurersbag.item.BagItem.getBagId(stack)) ? 1 : 0;
                }));
    }

    @SubscribeEvent
    public static void registerModels(net.neoforged.neoforge.client.event.ModelEvent.RegisterAdditional event) {
        event.register(WornBagLayer.POUCH_MODEL);
        event.register(WornBagLayer.DYED_POUCH_MODEL);
        event.register(PlacedBagRenderer.DYED_MODEL);
        event.register(PlacedBagRenderer.DYED_WALL_MODEL);
        event.register(PlacedBagRenderer.MODEL);
        event.register(PlacedBagRenderer.WALL_MODEL);
    }

    @SubscribeEvent
    public static void addLayers(net.neoforged.neoforge.client.event.EntityRenderersEvent.AddLayers event) {
        for (var skin : event.getSkins()) {
            if (event.getSkin(skin) instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer renderer) {
                renderer.addLayer(new WornBagLayer<>(renderer, com.adventurersbag.equipment.ShoulderBag::isWorn));
            }
        }
    }

    @SubscribeEvent
    public static void registerRenderers(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(com.adventurersbag.block.BagMakerBed.TYPE.get(),
                net.minecraft.client.renderer.blockentity.BedRenderer::new);
        event.registerEntityRenderer(com.adventurersbag.entity.BagMaker.TYPE.get(), BagMakerRenderer::new);
        event.registerBlockEntityRenderer(com.adventurersbag.block.BagBlock.TYPE.get(), context ->
                new BagBlockRenderer());
        event.registerEntityRenderer(com.adventurersbag.entity.PlacedBag.TYPE.get(), PlacedBagRenderer::new);
    }

    @SubscribeEvent public static void registerScreens(RegisterMenuScreensEvent event) {
        event.register(AdventurersBagMenus.BAG.get(), BagScreen::new);
        event.register(AdventurersBagMenus.BAG_MAKER.get(), BagMakerScreen::new);
        event.register(AdventurersBagMenus.CRAFTING.get(),BagCraftingScreen::new);
        event.register(AdventurersBagMenus.RECYCLING.get(),BagRecyclingScreen::new);
        event.register(AdventurersBagMenus.DISENCHANTING.get(),BagRecyclingScreen::new);
        event.register(AdventurersBagMenus.EXPANSION_PLANNER.get(), BagExpansionPlannerScreen::new);
    }
}
