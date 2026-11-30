package com.adventurersbag.dimension;

import com.mojang.authlib.GameProfile;
import com.adventurersbag.data.BagExtrasData;
import com.adventurersbag.data.BagRecord;
import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.inventory.LogicalInventory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("adventurersbag")
@PrefixGameTestTemplate(false)
public final class BagWorldRulesGameTest {
    @GameTest(template = "rooms/sample_lounge", timeoutTicks = 200)
    public static void leatherDisplayLoadsItsGallery(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var bagId = UUID.randomUUID();
        var database = BagWorldDataManager.get();
        test.assertTrue(database.registerShopDisplay(new BagRecord(bagId, UUID.randomUUID(), null,
                        new LogicalInventory(false))) && BagDimensions.assignNew(server, bagId),
                "Assign the leather display a pocket");
        test.runAfterDelay(2, () -> {
            var pocket = server.getLevel(ResourceKey.create(Registries.DIMENSION,
                    database.getRecord(bagId).getDimensionId()));
            var sample = ShopSampleRooms.forDisplayColor(-1);
            test.assertTrue(pocket != null && ShopSampleRooms.initialize(pocket, bagId, sample) != null,
                    "The original leather display builds the vanilla gallery with a safe landing");
            test.assertTrue(BagUnlockedChunksData.forLevel(pocket).count() > 4,
                    "The original display opens the full gallery");
            int floor = BagInterior.FLOOR_Y;
            var base = new BlockPos(0, floor, 16);
            test.assertTrue(pocket.getBlockState(base.offset(9, 1, 8)).is(Blocks.MAGENTA_CARPET)
                            && pocket.getBlockState(base.offset(10, 1, 8)).is(Blocks.MAGENTA_CARPET),
                    "The Base Room's magenta runner has no missing tiles");
            var lava = new BlockPos(0, floor, 64);
            int mushrooms = 0;
            for (var pos : BlockPos.betweenClosed(lava.above(), lava.offset(15, 1, 15))) {
                var state = pocket.getBlockState(pos);
                if (!state.is(Blocks.RED_MUSHROOM) && !state.is(Blocks.BROWN_MUSHROOM)) continue;
                test.assertTrue(pocket.getBlockState(pos.below()).is(BlockTags.MUSHROOM_GROW_BLOCK)
                                && state.canSurvive(pocket, pos),
                        "Lava Room mushrooms have a supporting block that works even in bright light");
                mushrooms++;
            }
            test.assertTrue(mushrooms == 8, "All eight Lava Room mushrooms survive gallery placement");
            var decoration = com.adventurersbag.item.BagItem.decoration(null);
            test.assertTrue("Leather Bag Display".equals(decoration.getHoverName().getString())
                            && com.adventurersbag.item.BagItem.getBagId(decoration) == null,
                    "The leather display has a named creative decoration without a bag record");
            test.succeed();
        });
    }

    @GameTest(template = "rooms/sample_lounge")
    public static void newBagKeepsItsAssignedDimension(GameTestHelper test) {
        var level = test.getLevel();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "bag-starter"),
                net.minecraft.server.level.ClientInformation.createDefault());
        var record = com.adventurersbag.item.BagItem.createStarterBag(player);
        test.assertTrue(record != null && record.getDimensionId() != null, "Return the assigned bag record");
        test.runAfterDelay(2, () -> {
            var pocket = com.adventurersbag.menu.BagMakerMenu.levelFor(player, record);
            test.assertTrue(pocket != null && BagInteriorData.get(pocket).setupPending(),
                    "The assigned pocket retains starter setup when it becomes available");
            var display = com.adventurersbag.item.BagItem.decoration(net.minecraft.world.item.DyeColor.RED);
            test.assertTrue(com.adventurersbag.item.BagItem.isDecoration(display)
                            && com.adventurersbag.item.BagItem.getBagId(display) == null,
                    "A colored creative display has no pocket dimension");
            test.succeed();
        });
    }

    @GameTest(template = "rooms/sample_lounge")
    public static void lootrTransferUsesOnlyThePlayersLoot(GameTestHelper test) throws ReflectiveOperationException {
        if (!net.neoforged.fml.ModList.get().isLoaded("lootr")) {
            test.succeed();
            return;
        }
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(3, 4, 3));
        var chest = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                net.minecraft.resources.ResourceLocation.parse("lootr:lootr_chest"));
        level.setBlockAndUpdate(pos, chest.defaultBlockState());
        var block = level.getBlockEntity(pos);
        var provider = Class.forName("noobanidus.mods.lootr.common.api.data.ILootrInfoProvider");
        var getInventory = Class.forName("noobanidus.mods.lootr.common.api.LootrAPI")
                .getMethod("getInventory", provider, ServerPlayer.class);
        var first = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "lootr-one"),
                net.minecraft.server.level.ClientInformation.createDefault());
        var second = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "lootr-two"),
                net.minecraft.server.level.ClientInformation.createDefault());
        first.setPos(Vec3.atBottomCenterOf(pos.south()));
        second.setPos(Vec3.atBottomCenterOf(pos.south()));
        var firstLoot = (net.minecraft.world.Container) getInventory.invoke(null, block, first);
        var secondLoot = (net.minecraft.world.Container) getInventory.invoke(null, block, second);
        firstLoot.setItem(0, new ItemStack(Items.DIAMOND, 9));
        secondLoot.setItem(0, new ItemStack(Items.EMERALD, 3));
        first.containerMenu = net.minecraft.world.inventory.ChestMenu.threeRows(1, first.getInventory(), firstLoot);
        second.containerMenu = net.minecraft.world.inventory.ChestMenu.threeRows(1, second.getInventory(), firstLoot);
        var source = com.adventurersbag.compat.LootrAccess.source(first);
        test.assertTrue(source == firstLoot && com.adventurersbag.treasure.TreasureTransport.supportedMenu(first),
                "The opened personal loot inventory enables the transfer button");
        test.assertTrue(com.adventurersbag.compat.LootrAccess.source(second) == null,
                "A menu with another player's inventory is rejected");
        var destination = new net.minecraft.world.SimpleContainer(1);
        test.assertTrue(com.adventurersbag.treasure.TreasureTransfer.move(source, 0, java.util.List.of(destination)) == 9
                        && firstLoot.getItem(0).isEmpty() && secondLoot.getItem(0).getCount() == 3,
                "Moving one player's loot leaves the other player's loot intact");
        test.succeed();
    }

    @GameTest(template = "rooms/sample_lounge")
    public static void sophisticatedTransferUsesOnlyStorageSlots(GameTestHelper test) throws ReflectiveOperationException {
        if (!net.neoforged.fml.ModList.get().isLoaded("sophisticatedstorage")) {
            test.succeed();
            return;
        }
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(3, 4, 3));
        var barrel = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                net.minecraft.resources.ResourceLocation.parse("sophisticatedstorage:barrel"));
        level.setBlockAndUpdate(pos, barrel.defaultBlockState());
        var storage = level.getBlockEntity(pos);
        var handler = com.adventurersbag.compat.SophisticatedStorageAccess.inventoryForRepair(storage);
        test.assertTrue(handler != null, "Resolve the Sophisticated Storage inventory");
        handler.setStackInSlot(0, new ItemStack(Items.DIAMOND, 9));

        var profile = new GameProfile(UUID.randomUUID(), "bag-storage-test");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player, cookie) {
            @Override public void send(Packet<?> packet, PacketSendListener listener) { }
        };
        player.setPos(Vec3.atBottomCenterOf(pos.south()));
        player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 3));
        var menu = Class.forName("net.p3pp3rf1y.sophisticatedstorage.common.gui.StorageContainerMenu")
                .getConstructor(int.class, net.minecraft.world.entity.player.Player.class, BlockPos.class)
                .newInstance(1, player, pos);
        player.containerMenu = (net.minecraft.world.inventory.AbstractContainerMenu) menu;

        var source = com.adventurersbag.compat.SophisticatedStorageAccess.source(player);
        test.assertTrue(source != null && source.entity() == storage && !source.slots().isEmpty(),
                "Transfer resolves the open Sophisticated Storage block entity and its extractable slots");
        test.assertTrue(source.slots().size() <= handler.getSlots() && source.slots().getFirst().getItem().is(Items.DIAMOND)
                && source.slots().stream().noneMatch(slot -> slot.getItem().is(Items.EMERALD)),
                "Player inventory items stay outside the source");
        test.assertTrue(com.adventurersbag.treasure.TreasureTransport.quickTransfer(player, 1, -1)
                .startsWith("Carry your current bag"), "The transfer button accepts the supported storage menu");
        var limitedPos = pos.south(2);
        var limited = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                net.minecraft.resources.ResourceLocation.parse("sophisticatedstorage:limited_barrel_1"));
        level.setBlockAndUpdate(limitedPos, limited.defaultBlockState());
        var limitedEntity = level.getBlockEntity(limitedPos);
        var limitedInventory = com.adventurersbag.compat.SophisticatedStorageAccess.inventoryForRepair(limitedEntity);
        test.assertTrue(limitedInventory != null, "Resolve Limited Barrel I inventory");
        limitedInventory.setStackInSlot(0, new ItemStack(Items.DIAMOND, 4096));
        player.containerMenu = (net.minecraft.world.inventory.AbstractContainerMenu)
                Class.forName("net.p3pp3rf1y.sophisticatedstorage.common.gui.LimitedBarrelContainerMenu")
                        .getConstructor(int.class, net.minecraft.world.entity.player.Player.class, BlockPos.class)
                        .newInstance(3, player, limitedPos);
        var limitedSource = com.adventurersbag.compat.SophisticatedStorageAccess.source(player);
        test.assertTrue(limitedSource != null && limitedSource.slots().size() == 1,
                "Resolve the one real Limited Barrel I slot");
        var withdrawn = com.adventurersbag.compat.SophisticatedStorageAccess.takeForTreasure(limitedEntity, limitedSource.slots().getFirst(), player);
        test.assertTrue(withdrawn.getCount() == 4095 && limitedInventory.getStackInSlot(0).getCount() == 1,
                "Stage the limited barrel's oversized stack and preserve its reservation");
        limitedInventory.setStackInSlot(0, new ItemStack(Items.DIAMOND, 4096));
        var db = BagWorldDataManager.get();
        var bagId = UUID.randomUUID();
        var record = new BagRecord(bagId, player.getUUID(), null, new LogicalInventory(false));
        var server = level.getServer();
        test.assertTrue(db.registerBag(record) && BagDimensions.assignNew(server, bagId),
                "Create a treasure destination");
        var limitedMenu = player.containerMenu;
        if (net.neoforged.fml.ModList.get().isLoaded("sophisticatedbackpacks")) {
            var backpackPos = pos.east();
            var backpack = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                    net.minecraft.resources.ResourceLocation.parse("sophisticatedbackpacks:backpack"));
            level.setBlockAndUpdate(backpackPos, backpack.defaultBlockState());
            var backpackEntity = level.getBlockEntity(backpackPos);
            String packageName = "net.p3pp3rf1y.sophisticatedbackpacks.common.gui.";
            var context = Class.forName(packageName + "BackpackContext$Block").getConstructor(BlockPos.class)
                    .newInstance(backpackPos);
            var backpackMenu = Class.forName(packageName + "BackpackContainer").getConstructor(int.class,
                    net.minecraft.world.entity.player.Player.class, Class.forName(packageName + "BackpackContext"))
                    .newInstance(2, player, context);
            player.containerMenu = (net.minecraft.world.inventory.AbstractContainerMenu) backpackMenu;
            var backpackSource = com.adventurersbag.compat.SophisticatedStorageAccess.source(player);
            test.assertTrue(backpackSource != null && backpackSource.entity() == backpackEntity
                            && com.adventurersbag.treasure.TreasureTransport.supportedMenu(player),
                    "The placed backpack's own menu enables the transfer button");
        }
        test.runAfterDelay(5, () -> {
            player.containerMenu = limitedMenu;
            var bagLevel = server.getLevel(ResourceKey.create(Registries.DIMENSION, BagDimensions.idFor(bagId)));
            test.assertTrue(bagLevel != null, "Load the treasure room");
            var treasure = new BlockPos(20, 65, 20);
            bagLevel.getChunkAt(treasure);
            bagLevel.setBlockAndUpdate(treasure, Blocks.CHEST.defaultBlockState());
            var destination = (net.minecraft.world.Container) bagLevel.getBlockEntity(treasure);
            for (int i = 1; i < destination.getContainerSize(); i++)
                destination.setItem(i, new ItemStack(Items.DIRT, 64));
            player.getInventory().setItem(1, com.adventurersbag.item.BagItem.create(record));
            var result = com.adventurersbag.treasure.TreasureTransport.quickTransfer(player, 3, -1);
            test.assertTrue(result.contains("Moved 64 items") && destination.getItem(0).is(Items.DIAMOND)
                            && destination.getItem(0).getCount() == 64 && limitedInventory.getStackInSlot(0).getCount() == 4032,
                    "Send the Limited Barrel I contents to the real treasure room and keep the remainder: " + result);
            test.succeed();
        });
    }

    @GameTest(template = "rooms/sample_lounge")
    public static void limitedBarrelTwoTransfersAllSlots(GameTestHelper test) throws ReflectiveOperationException {
        testLimitedBarrelTransfer(test, 2, -1);
    }

    @GameTest(template = "rooms/sample_lounge")
    public static void limitedBarrelThreeTransfersSelectedSlot(GameTestHelper test) throws ReflectiveOperationException {
        testLimitedBarrelTransfer(test, 3, 2);
    }

    private static void testLimitedBarrelTransfer(GameTestHelper test, int size, int selected)
            throws ReflectiveOperationException {
        if (!net.neoforged.fml.ModList.get().isLoaded("sophisticatedstorage")) {
            test.succeed();
            return;
        }
        var level = test.getLevel();
        var server = level.getServer();
        var pos = test.absolutePos(new BlockPos(3, 4, 3));
        var block = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                net.minecraft.resources.ResourceLocation.parse("sophisticatedstorage:limited_barrel_" + size));
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        var barrel = level.getBlockEntity(pos);
        var inventory = com.adventurersbag.compat.SophisticatedStorageAccess.inventoryForRepair(barrel);
        test.assertTrue(inventory != null && inventory.getSlots() == size, "Resolve all Limited Barrel slots");
        for (int i = 0; i < size; i++)
            inventory.setStackInSlot(i, new ItemStack(List.of(Items.DIAMOND, Items.GOLD_INGOT, Items.EMERALD).get(i), 128));
        barrel.getClass().getMethod("toggleLock").invoke(barrel);

        var profile = new GameProfile(UUID.randomUUID(), "barrel-" + size + "-test");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, level, profile, cookie.clientInformation());
        new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), player, cookie) {
            @Override public void send(Packet<?> packet, PacketSendListener listener) { }
        };
        player.setPos(Vec3.atBottomCenterOf(pos.south()));
        player.containerMenu = (net.minecraft.world.inventory.AbstractContainerMenu)
                Class.forName("net.p3pp3rf1y.sophisticatedstorage.common.gui.LimitedBarrelContainerMenu")
                        .getConstructor(int.class, net.minecraft.world.entity.player.Player.class, BlockPos.class)
                        .newInstance(1, player, pos);
        // Core caches GUI accessibility separately from its backing barrel handler.
        var accessibility = Class.forName("net.p3pp3rf1y.sophisticatedcore.common.gui.StorageContainerMenuBase")
                .getDeclaredField("inaccessibleSlots");
        accessibility.setAccessible(true);
        @SuppressWarnings("unchecked")
        var cached = (java.util.Set<Integer>) accessibility.get(player.containerMenu);
        for (int i = 0; i < size; i++) cached.add(i);
        test.assertTrue(!player.containerMenu.getSlot(0).mayPickup(player), "Reproduce stale GUI accessibility");
        var database = BagWorldDataManager.get();
        var bag = UUID.randomUUID();
        var record = new BagRecord(bag, player.getUUID(), null, new LogicalInventory(false));
        test.assertTrue(database.registerBag(record) && BagDimensions.assignNew(server, bag), "Create treasure destination");
        test.runAfterDelay(5, () -> {
            var destination = server.getLevel(ResourceKey.create(Registries.DIMENSION, BagDimensions.idFor(bag)));
            test.assertTrue(destination != null, "Load treasure destination");
            var chest = new BlockPos(20, 65, 20);
            destination.getChunkAt(chest);
            destination.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
            player.getInventory().setItem(0, com.adventurersbag.item.BagItem.create(record));
            var result = com.adventurersbag.treasure.TreasureTransport.quickTransfer(player, 1, selected);
            int expected = selected < 0 ? size * 128 : 128;
            test.assertTrue(result.contains("Moved " + expected + " items"), "Limited Barrel transfer: " + result);
            var target = (net.minecraft.world.Container) destination.getBlockEntity(chest);
            int count = 0;
            for (int i = 0; i < target.getContainerSize(); i++) count += target.getItem(i).getCount();
            test.assertTrue(count == expected, "Chest receives exact quantity");
            for (int i = 0; i < size; i++)
                test.assertTrue(inventory.getStackInSlot(i).getCount() == (selected < 0 || selected == i ? 0 : 128),
                        "Only selected source slots change");
            test.succeed();
        });
    }

    @GameTest(template = "rooms/sample_lounge")
    public static void exitLandingChecksFullBodyAndImmediateThreats(GameTestHelper test) {
        var level = test.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), "bag-exit-test");
        var player = new ServerPlayer(level.getServer(), level, profile,
                CommonListenerCookie.createInitial(profile, false).clientInformation());
        var feet = test.absolutePos(new BlockPos(2, 4, 2));
        var center = Vec3.atBottomCenterOf(feet);
        level.setBlockAndUpdate(feet.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(feet.east().below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(feet.above(), Blocks.AIR.defaultBlockState());
        for (var hazard : new net.minecraft.world.level.block.Block[] {
                Blocks.END_PORTAL, Blocks.END_GATEWAY, Blocks.NETHER_PORTAL}) {
            level.setBlockAndUpdate(feet, hazard.defaultBlockState());
            test.assertFalse(BagTravel.canLand(level, player, center, BagTravel.LandingSurface.GROUND),
                    "An active " + hazard + " is an unsafe exit");
        }
        level.setBlockAndUpdate(feet, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(feet.east(), Blocks.FIRE.defaultBlockState());
        test.assertFalse(BagTravel.canLand(level, player, center.add(0.4, 0, 0), BagTravel.LandingSurface.GROUND),
                "An off-center landing overlaps the fire in the next block");
        level.setBlockAndUpdate(feet.east(), Blocks.AIR.defaultBlockState());

        var border = level.getWorldBorder();
        double oldX = border.getCenterX(), oldZ = border.getCenterZ(), oldSize = border.getSize();
        try {
            border.setCenter(center.x - 15.9, center.z);
            border.setSize(32);
            test.assertFalse(BagTravel.canLand(level, player, center, BagTravel.LandingSurface.GROUND),
                    "A landing whose center is inside the border but whose body protrudes is unsafe");
        } finally {
            border.setCenter(oldX, oldZ);
            border.setSize(oldSize);
        }
        test.assertTrue(BagTravel.canLand(level, player, center, BagTravel.LandingSurface.GROUND),
                "Clear supported ground is safe");

        var tnt = EntityType.TNT.create(level);
        tnt.setPos(center.add(3, 0, 0));
        level.addFreshEntity(tnt);
        try {
            test.assertFalse(BagTravel.canLand(level, player, center, BagTravel.LandingSurface.PLATFORM),
                    "An emergency platform is unsafe near primed TNT");
        } finally {
            tnt.discard();
        }

        var arrow = EntityType.ARROW.create(level);
        arrow.setPos(center.add(0, 1, -2));
        arrow.setDeltaMovement(0, 0, 1);
        level.addFreshEntity(arrow);
        try {
            test.assertFalse(BagTravel.canLand(level, player, center, BagTravel.LandingSurface.GROUND),
                    "An incoming arrow makes the landing unsafe");
            arrow.setDeltaMovement(0, 0, -1);
            test.assertTrue(BagTravel.canLand(level, player, center, BagTravel.LandingSurface.GROUND),
                    "An arrow moving away leaves the landing available");
        } finally {
            arrow.discard();
        }

        level.setBlockAndUpdate(feet, Blocks.WATER.defaultBlockState());
        level.setBlockAndUpdate(feet.above(), Blocks.WATER.defaultBlockState());
        test.assertTrue(BagTravel.canLand(level, player, center, BagTravel.LandingSurface.WATER),
                "Clear water remains available for intentional diving returns");
        test.assertFalse(BagTravel.canLand(level, player, center, BagTravel.LandingSurface.GROUND),
                "Ordinary exits cannot land underwater");
        test.succeed();
    }

    @GameTest(template = "rooms/sample_lounge", timeoutTicks = 520)
    public static void bagPortalAndSleepUseVanillaBehavior(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var database = BagWorldDataManager.get();
        var id = UUID.randomUUID();
        var profile = new GameProfile(UUID.randomUUID(), "bag-sleep-test");
        test.assertTrue(database.registerBag(new BagRecord(id, profile.getId(), null, new LogicalInventory(false)))
                && BagDimensions.assignNew(server, id), "Create a pocket dimension for the test");
        var originalTime = server.overworld().getDayTime();
        test.runAfterDelay(5, () -> {
            var bag = server.getLevel(ResourceKey.create(Registries.DIMENSION, BagDimensions.idFor(id)));
            test.assertTrue(bag != null, "The pocket dimension is loaded");
            var bagPos = new BlockPos(5, 65, 5);
            var placedBagState = com.adventurersbag.block.BagBlock.BLOCK.get().defaultBlockState();
            var item = com.adventurersbag.item.BagItem.create(database.getRecord(id));
            var capability = net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK;
            var outside = test.absolutePos(new BlockPos(4, 4, 4));
            var previous = test.getLevel().getBlockState(outside);
            test.getLevel().setBlockAndUpdate(outside, placedBagState);
            try {
                var storage = (com.adventurersbag.block.BagBlock.Storage) test.getLevel().getBlockEntity(outside);
                storage.setBag(item);
                var registries = server.registryAccess();
                var legacyId = net.minecraft.resources.ResourceLocation.parse("adventurersbag:satchel");
                var palette = new net.minecraft.nbt.CompoundTag();
                palette.putString("Name", legacyId.toString());
                var restoredState = net.minecraft.world.level.block.state.BlockState.CODEC
                        .parse(net.minecraft.nbt.NbtOps.INSTANCE, palette).getOrThrow();
                test.assertTrue(restoredState.is(placedBagState.getBlock()), "Old chunk palettes resolve to the bag block");
                var saved = storage.saveWithFullMetadata(registries);
                saved.putString("id", legacyId.toString());
                test.assertTrue(net.minecraft.world.level.block.entity.BlockEntity
                                .loadStatic(outside, restoredState, saved, registries) instanceof com.adventurersbag.block.BagBlock.Storage,
                        "Old block entity IDs load the bag storage");
                test.assertTrue(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                                .get(net.minecraft.resources.ResourceLocation.parse("adventurersbag:placed_satchel"))
                                == com.adventurersbag.entity.PlacedBag.TYPE.get(),
                        "Old placed bag entity IDs resolve to their current type");
                test.assertTrue(test.getLevel().getCapability(capability, outside, Direction.UP) == null,
                        "A placed bag exposes no item handler outside its own dimension");
            } finally {
                test.getLevel().setBlockAndUpdate(outside, previous);
            }
            bag.setBlockAndUpdate(bagPos, placedBagState);
            ((com.adventurersbag.block.BagBlock.Storage) bag.getBlockEntity(bagPos)).setBag(item);
            var handler = bag.getCapability(capability, bagPos, Direction.UP);
            test.assertTrue(handler != null, "A bound bag retains automation inside its own dimension");
            var cobble = new ItemStack(Items.COBBLESTONE, 12);
            test.assertTrue(handler.insertItem(0, cobble, true).isEmpty() && database.getLogicalCount(id, 0) == 0,
                    "Simulation does not mutate the bag");
            test.assertTrue(handler.insertItem(0, cobble, false).isEmpty() && database.getLogicalCount(id, 0) == 12,
                    "Insertion reaches the logical inventory without a player");
            test.assertTrue(handler.extractItem(0, 5, false).getCount() == 5 && database.getLogicalCount(id, 0) == 7,
                    "Extraction debits the logical inventory");
            test.assertTrue(database.expandStorage(id, profile.getId()), "Expand the automation test bag");
            var bulk = cobble.copyWithCount(2_000_000);
            test.assertTrue(handler.insertItem(1, bulk, true).isEmpty() && database.getLogicalCount(id, 1) == 0,
                    "Simulate accepting the entire bulk offer without mutation");
            test.assertTrue(handler.insertItem(1, bulk, false).isEmpty()
                    && database.getLogicalCount(id, 1) == 2_000_000 && bulk.getCount() == 2_000_000,
                    "Accept millions of items in one call without changing the caller's stack");
            test.assertTrue(handler.extractItem(1, 1_500_000, true).getCount() == 64,
                    "The standard capability still extracts legal stacks");
            var pull = ((com.adventurersbag.compat.MekanismBulkSource) handler).mekanismPullHandler();
            test.assertTrue(pull.extractItem(1, 1_500_000, true).getCount() == 1_500_000
                    && database.getLogicalCount(id, 1) == 2_000_000, "A bulk pull simulation leaves stock intact");
            if (net.neoforged.fml.ModList.get().isLoaded("mekanism")) {
                try {
                    var requestClass = Class.forName("mekanism.common.lib.inventory.TransitRequest");
                    var request = (Iterable<?>) requestClass.getMethod("anyItem",
                            net.neoforged.neoforge.items.IItemHandler.class, int.class).invoke(null, pull, 1_500_000);
                    var planned = request.iterator().next();
                    test.assertTrue(database.getLogicalCount(id, 1) == 2_000_000, "Mekanism plans without withdrawing");
                    var extracted = (ItemStack) planned.getClass().getMethod("use", int.class).invoke(planned, 750_000);
                    test.assertTrue(extracted.getCount() == 750_000 && database.getLogicalCount(id, 1) == 1_250_000,
                            "Mekanism commits only the amount the route accepted");
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException("Unable to exercise Mekanism's transit request", e);
                }
            }
            test.assertFalse(handler.insertItem(1, item, false).isEmpty(), "Automation cannot insert bags");
            bag.removeBlock(bagPos, false);
            test.assertTrue(handler.extractItem(0, 5, false).isEmpty(), "A cached handler is revoked on removal");
            test.assertTrue(pull.extractItem(1, 500_000, false).isEmpty(), "A cached bulk pull is revoked on removal");

            var sword = new ItemStack(Items.DIAMOND_SWORD);
            sword.setDamageValue(200);
            database.insertIntoSlot(id, 2, sword.copy());
            var barrelPos = new BlockPos(6, 65, 5);
            bag.setBlockAndUpdate(barrelPos, Blocks.BARREL.defaultBlockState());
            var barrel = (net.minecraft.world.level.block.entity.BarrelBlockEntity) bag.getBlockEntity(barrelPos);
            barrel.setItem(0, sword.copy());

            var frame = Blocks.END_PORTAL_FRAME.defaultBlockState().setValue(EndPortalFrameBlock.HAS_EYE, true);
            for (int offset = 1; offset <= 3; offset++) {
                bag.setBlockAndUpdate(new BlockPos(8 + offset, 65, 8), frame.setValue(EndPortalFrameBlock.FACING, Direction.SOUTH));
                bag.setBlockAndUpdate(new BlockPos(8 + offset, 65, 12), frame.setValue(EndPortalFrameBlock.FACING, Direction.NORTH));
                bag.setBlockAndUpdate(new BlockPos(8, 65, 8 + offset), frame.setValue(EndPortalFrameBlock.FACING, Direction.EAST));
                bag.setBlockAndUpdate(new BlockPos(12, 65, 8 + offset), frame.setValue(EndPortalFrameBlock.FACING, Direction.WEST));
            }
            var finalFrame = new BlockPos(10, 65, 8);
            bag.setBlockAndUpdate(finalFrame, bag.getBlockState(finalFrame).setValue(EndPortalFrameBlock.HAS_EYE, false));
            var eye = new ItemStack(Items.ENDER_EYE);
            Items.ENDER_EYE.useOn(new UseOnContext(bag, null, InteractionHand.MAIN_HAND, eye,
                    new BlockHitResult(Vec3.atCenterOf(finalFrame), Direction.UP, finalFrame, false)));
            for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(9, 65, 9), new BlockPos(11, 65, 11)))
                test.assertTrue(bag.getBlockState(pos).is(Blocks.END_PORTAL), "The last Eye opens the portal in the bag");

            var head = new BlockPos(3, 65, 4);
            var foot = head.north();
            bag.setBlockAndUpdate(head.below(), Blocks.STONE.defaultBlockState());
            bag.setBlockAndUpdate(foot.below(), Blocks.STONE.defaultBlockState());
            var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
            bag.setBlockAndUpdate(foot, bed);
            bag.setBlockAndUpdate(head, bed.setValue(BedBlock.PART, BedPart.HEAD));
            server.overworld().setDayTime(13000);
            bag.setDayTime(13000);
            var cookie = CommonListenerCookie.createInitial(profile, false);
            var player = new ServerPlayer(server, bag, profile, cookie.clientInformation()) {
                @Override public void tick() {
                    super.tick();
                    doTick(); // A real connection calls this once per tick.
                }
            };
            new ServerGamePacketListenerImpl(server, new Connection(PacketFlow.SERVERBOUND), player, cookie) {
                @Override public void send(Packet<?> packet, PacketSendListener listener) { }
            };
            player.setPos(foot.getX() + 0.5, foot.getY(), foot.getZ() + 0.5);
            bag.addNewPlayer(player);
            test.runAfterDelay(5, () -> {
                test.assertTrue(player.startSleepInBed(head).right().isPresent(), "The player enters the bed");
                test.runAfterDelay(20, () -> test.assertTrue(player.isSleeping()
                        && server.overworld().getDayTime() < 24000, "The player stays asleep before the vanilla timer expires"));
                test.runAfterDelay(105, () -> {
                    test.assertTrue(!player.isSleeping() && server.overworld().getDayTime() >= 24000,
                            "Vanilla deep sleep advances the shared clock and wakes the player. Timer: "
                                    + player.getSleepTimer() + ", overworld time: " + server.overworld().getDayTime());
                    server.overworld().setDayTime(originalTime);
                    test.assertTrue(database.getItemStack(id, 2).getDamageValue() < 200,
                            "The bag inventory repairs while the owner is inside");
                    test.succeedWhen(() -> {
                        test.assertTrue(barrel.getItem(0).getDamageValue() < 200,
                                "A barrel in an unlocked room without a treasure tag repairs on its room's pulse");
                        bag.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
                        database.removeBag(id);
                    });
                });
            });
        });
    }

    @GameTest(template = "rooms/sample_lounge")
    public static void hostileGriefingAndVillagerSettings(GameTestHelper test) {
        var level = test.getLevel();
        var database = BagWorldDataManager.get();
        var bag = new BagRecord(UUID.randomUUID(), UUID.randomUUID(), level.dimension().location(), new LogicalInventory(false));
        test.assertTrue(database.registerBag(bag), "Treat this test dimension as a bag");
        var extras = BagExtrasData.forServer(level.getServer());
        try {
            var creeper = EntityType.CREEPER.create(level);
            var enderman = EntityType.ENDERMAN.create(level);
            var villager = EntityType.VILLAGER.create(level);
            test.assertFalse(EventHooks.canEntityGrief(level, creeper), "Creepers cannot grief");
            test.assertFalse(EventHooks.canEntityGrief(level, enderman), "Endermen cannot pick up or place blocks");

            var pos = test.absolutePos(new BlockPos(1, 1, 1));
            BagExpansionRoomsData.forLevel(level).markGenerated(pos.getX() >> 4, pos.getZ() >> 4);
            level.setBlockAndUpdate(pos, Blocks.OAK_PLANKS.defaultBlockState());
            level.explode(creeper, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 3, Level.ExplosionInteraction.TNT);
            test.assertTrue(level.getBlockState(pos).is(Blocks.OAK_PLANKS), "A hostile explosion preserves unlocked blocks");

            var door = (DoorBlock) Blocks.OAK_DOOR;
            var doorPos = pos.above();
            level.setBlockAndUpdate(doorPos, door.defaultBlockState());
            level.setBlockAndUpdate(doorPos.above(), door.defaultBlockState().setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
            test.assertFalse(EventHooks.canEntityGrief(level, villager), "Villager farming defaults to off");
            door.setOpen(villager, level, level.getBlockState(doorPos), doorPos, true);
            test.assertFalse(door.isOpen(level.getBlockState(doorPos)), "Villager cannot open the door with the setting off");

            extras.setVillagersWork(bag.getBagId(), true);
            test.assertTrue(EventHooks.canEntityGrief(level, villager), "Owner can enable villager farming");
            door.setOpen(villager, level, level.getBlockState(doorPos), doorPos, true);
            test.assertTrue(door.isOpen(level.getBlockState(doorPos)), "Enabled villager can open the door");
            test.assertFalse(EventHooks.canEntityGrief(level, enderman), "Villager setting does not enable hostile griefing");
            test.succeed();
        } finally {
            database.removeBag(bag.getBagId());
            extras.removeBag(bag.getBagId());
        }
    }
}
