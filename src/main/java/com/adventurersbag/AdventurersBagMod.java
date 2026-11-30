package com.adventurersbag;

import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.data.BagExtrasDataManager;
import com.adventurersbag.dimension.BagDimensions;
import com.adventurersbag.dimension.BagChunkProtection;
import com.adventurersbag.dimension.BagTravel;
import com.adventurersbag.dimension.GrayLandBlocks;
import com.adventurersbag.dimension.GrayLandCleanupData;
import com.adventurersbag.dimension.BagVoidItems;
import com.adventurersbag.dimension.BagWorldRules;
import com.adventurersbag.command.AdventurersBagCommands;
import com.adventurersbag.item.AdventurersBagItems;
import com.adventurersbag.menu.AdventurersBagMenus;
import com.adventurersbag.network.BagSchematicUpload;
import com.adventurersbag.config.BagConfigFiles;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

/**
 * Main entry point for the Adventurer's Bags mod.
 */
@Mod(AdventurersBagMod.MOD_ID)
public class AdventurersBagMod {

    public static final String MOD_ID = "adventurersbag";

    public static final Logger LOGGER = LogUtils.getLogger();

    public AdventurersBagMod(IEventBus modEventBus, ModContainer modContainer) {
        LOGGER.info("Adventurer's Bags loaded.");

        com.adventurersbag.equipment.ShoulderBag.ATTACHMENTS.register(modEventBus);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                com.adventurersbag.equipment.ShoulderBag::startTracking);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) -> {
                    if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
                        com.adventurersbag.entity.BagMakerShop.onLogin(player);
                        com.adventurersbag.equipment.ShoulderBag.onLogin(player);
                    }
                });
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent event) -> {
                    if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)
                        com.adventurersbag.equipment.ShoulderBag.sync(player);
                });
        com.adventurersbag.entity.BagMaker.TYPES.register(modEventBus);
        com.adventurersbag.entity.AdventurersBagsVillageStructure.register(modEventBus);
        // Resolve the IDs written by older saves to the renamed registrations.
        var oldBagId = ResourceLocation.fromNamespaceAndPath(MOD_ID, "satchel");
        var bagId = ResourceLocation.fromNamespaceAndPath(MOD_ID, "bag");
        com.adventurersbag.block.BagBlock.BLOCKS.addAlias(oldBagId, bagId);
        com.adventurersbag.block.BagBlock.ENTITIES.addAlias(oldBagId, bagId);
        com.adventurersbag.entity.PlacedBag.TYPES.addAlias(
                ResourceLocation.fromNamespaceAndPath(MOD_ID, "placed_satchel"),
                ResourceLocation.fromNamespaceAndPath(MOD_ID, "placed_bag"));
        com.adventurersbag.entity.PlacedBag.TYPES.register(modEventBus);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                com.adventurersbag.entity.PlacedBag::onAttack);
        modEventBus.addListener(com.adventurersbag.entity.BagMaker::registerAttributes);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                com.adventurersbag.entity.BagMaker::onLeaveLevel);
        BagConfigFiles.register(modContainer);
        com.adventurersbag.rooms.pack.RoomPacks.register();
        com.adventurersbag.compat.MeService.register();
        com.adventurersbag.treasure.TreasureTransport.register();
        com.adventurersbag.treasure.StructureMoveTransport.register();
        com.adventurersbag.dimension.BagCompanions.register();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.level.BlockEvent.BreakEvent event) -> {
                    if (event.getState().getBlock() instanceof com.adventurersbag.block.BagBlock
                            && !(event.getLevel().getBlockEntity(event.getPos()) instanceof com.adventurersbag.block.BagBlock.Storage storage
                                && storage.isDecoration() && event.getPlayer().isCreative()
                                && com.adventurersbag.rooms.BagAccess.inDimension(event.getPlayer()).ordinal()
                                    >= com.adventurersbag.data.BagWorldData.Access.BUILD.ordinal()))
                        event.setCanceled(true);
                });
        com.adventurersbag.block.BagMakerBed.register();
        com.adventurersbag.block.BagBlock.BLOCKS.register(modEventBus);
        com.adventurersbag.block.BagBlock.ENTITIES.register(modEventBus);
        modEventBus.addListener(com.adventurersbag.block.BagBlock::registerCapabilities);
        modEventBus.addListener((net.neoforged.fml.event.lifecycle.InterModEnqueueEvent event) -> {
            for (String screen : java.util.List.of("BagScreen", "BagCraftingScreen", "BagRecyclingScreen")) {
                net.neoforged.fml.InterModComms.sendTo(MOD_ID, "invtweaks", "blacklist-screen",
                        () -> "com.adventurersbag.client." + screen);
            }
        });
        GrayLandBlocks.BLOCKS.register(modEventBus);
        AdventurersBagItems.ITEMS.register(modEventBus);
        AdventurersBagItems.TABS.register(modEventBus);
        modEventBus.addListener(AdventurersBagItems::addCreativeItems);
        AdventurersBagMenus.MENUS.register(modEventBus);
        BagSchematicUpload.register(modEventBus);
        BagWorldDataManager.registerEvents();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(com.adventurersbag.entity.BagMakerShop::prepareWorldgen);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(com.adventurersbag.entity.BagMakerShop::markNewWorld);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(com.adventurersbag.entity.BagMakerShop::place);
        BagExtrasDataManager.registerEvents();
        BagDimensions.registerEvents();
        BagTravel.registerEvents();
        GrayLandCleanupData.registerEvents();
        BagVoidItems.registerEvents();
        com.adventurersbag.repair.BagRepair.register();
        BagWorldRules.registerEvents();
        BagChunkProtection.registerEvents();
        com.adventurersbag.rooms.BagAccess.register();
        AdventurersBagCommands.register();
    }
}
