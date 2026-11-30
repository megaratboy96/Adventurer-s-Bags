package com.adventurersbag.inventory;

import com.adventurersbag.data.BagRecord;
import com.adventurersbag.data.BagWorldData;
import com.adventurersbag.data.BagWorldDataManager;
import com.adventurersbag.item.BagItem;
import com.adventurersbag.menu.BagShopPrices;
import com.adventurersbag.menu.ReadOnlyBagMenu;
import com.adventurersbag.menu.ReadOnlyBagPage;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

@GameTestHolder("adventurersbag")
@PrefixGameTestTemplate(false)
public final class ExpandedStorageGameTest {
    @GameTest(template = "rooms/sample_lounge")
    public static void killCommandSkipsDroppedBags(GameTestHelper test) {
        var level = test.getLevel();
        var position = test.absolutePos(new net.minecraft.core.BlockPos(1, 1, 1));
        var record = new BagRecord(UUID.randomUUID(), UUID.randomUUID(), null, new LogicalInventory(false));
        var bag = new net.minecraft.world.entity.item.ItemEntity(level, position.getX(), position.getY(),
                position.getZ(), BagItem.create(record));
        var ordinary = new net.minecraft.world.entity.item.ItemEntity(level, position.getX(), position.getY(),
                position.getZ(), new ItemStack(Items.COBBLESTONE));
        String tag = "bag_kill_test_" + record.getBagId();
        bag.addTag(tag);
        ordinary.addTag(tag);
        test.assertTrue(level.addFreshEntity(bag) && level.addFreshEntity(ordinary), "Spawn both dropped items");
        try {
            var server = level.getServer();
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                    "kill @e[tag=" + tag + "]");
            test.assertTrue(bag.isAlive(), "The dropped bag survives /kill");
            test.assertFalse(ordinary.isAlive(), "Ordinary dropped items still die");
            test.succeed();
        } finally {
            bag.discard();
            ordinary.discard();
        }
    }

    @GameTest(template = "rooms/sample_lounge")
    public static void nestedBagsStopAfterOneLayer(GameTestHelper test) {
        var player = test.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        // Keep these records local to this test.
        var database = new BagWorldData();
        var outer = new BagRecord(UUID.randomUUID(), player.getUUID(), null, new LogicalInventory(false));
        var inner = new BagRecord(UUID.randomUUID(), player.getUUID(), null, new LogicalInventory(false));
        var third = new BagRecord(UUID.randomUUID(), player.getUUID(), null, new LogicalInventory(false));
        test.assertTrue(database.registerBag(outer) && database.registerBag(inner) && database.registerBag(third),
                "Register three bags for the same owner");
        var outerItem = BagItem.create(outer);
        var innerItem = BagItem.create(inner);
        var thirdItem = BagItem.create(third);
        test.assertTrue(database.insertIntoSlot(outer.getBagId(), 0, innerItem).isEmpty(),
                "A bag can be placed in another bag's item slot");
        test.assertFalse(database.canStore(inner.getBagId(), thirdItem), "A stored bag cannot contain a third bag");
        test.assertFalse(database.canStore(third.getBagId(), outerItem), "A bag with a child cannot be nested");
        test.assertFalse(database.canStore(outer.getBagId(), outerItem), "A bag cannot contain itself");
        test.assertFalse(database.canStore(third.getBagId(), innerItem), "The same bag cannot be stored twice");
        var shulker = new ItemStack(Items.SHULKER_BOX);
        shulker.set(net.minecraft.core.component.DataComponents.CONTAINER,
                net.minecraft.world.item.component.ItemContainerContents.fromItems(java.util.List.of(thirdItem)));
        test.assertFalse(database.canStore(outer.getBagId(), shulker), "A shulker cannot conceal another bag");
        test.assertTrue(ItemStack.matches(innerItem, database.extract(outer.getBagId(), 0, 1)),
                "The nested bag can be withdrawn");
        test.assertTrue(database.canStore(inner.getBagId(), thirdItem), "Withdrawing clears the nesting restriction");
        test.succeed();
    }

    @GameTest(template = "rooms/sample_lounge")
    public static void expandedBagAtIntegerLimit(GameTestHelper test) {
        var player = test.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        var database = BagWorldDataManager.get();
        UUID id = UUID.randomUUID();
        var record = new BagRecord(id, player.getUUID(), null, new LogicalInventory(false));
        test.assertTrue(database.registerBag(record), "Register a base bag");
        try {
            database.insertIntoSlot(id, 143, new ItemStack(Items.DIAMOND, 17));
            player.getInventory().setItem(0, BagItem.create(record));
            player.getInventory().setItem(1, new ItemStack(Items.NETHER_STAR));
            player.getInventory().setItem(2, new ItemStack(Items.SHULKER_SHELL, 7));
            test.assertFalse(BagShopPrices.canPay(player, BagShopPrices.EXPANDED_STORAGE), "Seven shells must fail");
            player.getInventory().setItem(3, new ItemStack(Items.SHULKER_SHELL));
            test.assertTrue(BagShopPrices.canPay(player, BagShopPrices.EXPANDED_STORAGE), "Exact price across two stacks");
            test.assertTrue(database.expandStorage(id, player.getUUID()), "Owner can expand the bag");
            BagShopPrices.pay(player, BagShopPrices.EXPANDED_STORAGE);
            test.assertTrue(player.getInventory().getItem(1).isEmpty()
                    && player.getInventory().getItem(2).isEmpty() && player.getInventory().getItem(3).isEmpty(),
                    "Charge exactly one star and eight shells");
            test.assertFalse(database.expandStorage(id, player.getUUID()), "Reject a second upgrade");
            test.assertTrue(database.getSlotCount(id) == 360 && database.getLogicalCount(id, 143) == 17,
                    "Expand without moving existing stacks");

            var before = database.craftingSnapshot(id);
            var seeded = before.copy();
            seeded.restoreSlot(0, new ItemStack(Items.COBBLESTONE), Integer.MAX_VALUE);
            seeded.restoreSlot(359, new ItemStack(Items.COBBLESTONE), Integer.MAX_VALUE);
            test.assertTrue(database.commitCrafting(id, before, seeded), "Seed both full logical slots");
            var menu = new ReadOnlyBagMenu(1, player.getInventory(), new ReadOnlyBagPage(database, id, player.getUUID(), 0));
            menu.clicked(0, 0, ClickType.PICKUP, player);
            test.assertTrue(menu.getCarried().getCount() == 64 && database.getLogicalCount(id, 0) == Integer.MAX_VALUE - 64,
                    "The real bag menu withdraws one vanilla stack from a maxed slot");
            menu.clicked(0, 0, ClickType.PICKUP, player);
            test.assertTrue(menu.getCarried().isEmpty() && database.getLogicalCount(id, 0) == Integer.MAX_VALUE,
                    "Returning the stack reaches the cap without overflow");
            menu.setCarried(new ItemStack(Items.COBBLESTONE));
            menu.clicked(0, 0, ClickType.PICKUP, player);
            test.assertTrue(menu.getCarried().getCount() == 1 && database.getLogicalCount(id, 0) == Integer.MAX_VALUE,
                    "A full slot leaves the extra item on the cursor");
            test.assertTrue(database.craftingSnapshot(id).getTotalCount() == 2L * Integer.MAX_VALUE + 17,
                    "Totals can exceed a signed integer");
            menu.setCarried(ItemStack.EMPTY);
            test.assertTrue(menu.clickMenuButton(player, ReadOnlyBagMenu.SORT_COUNT_ONCE), "Sort full logical slots");
            var registries = test.getLevel().registryAccess();
            var reloaded = BagWorldData.load(database.save(new net.minecraft.nbt.CompoundTag(), registries), registries);
            test.assertTrue(reloaded.getLogicalCount(id, 0) == Integer.MAX_VALUE
                    && reloaded.getLogicalCount(id, 1) == Integer.MAX_VALUE
                    && reloaded.craftingSnapshot(id).getTotalCount() == 2L * Integer.MAX_VALUE + 17,
                    "Sorting and save/reload preserve both maxed slots");
            var clientMenu = new ReadOnlyBagMenu(1, player.getInventory());
            clientMenu.setData(0, (short) Integer.MAX_VALUE);
            clientMenu.setData(1, (short) (Integer.MAX_VALUE >>> 16));
            test.assertTrue(clientMenu.expandedStoredCount(0) == Integer.MAX_VALUE,
                    "The menu data preserves the exact cap across signed-short updates");
            var previews = new java.util.ArrayList<>(java.util.Collections.nCopies(54, ItemStack.EMPTY));
            var counts = new java.util.ArrayList<>(java.util.Collections.nCopies(54, 0L));
            previews.set(0, new ItemStack(Items.GOLD_INGOT));
            counts.set(0, 7400L);
            clientMenu.applyMePreview(new com.adventurersbag.compat.MePackets.State(
                    clientMenu.containerId, "Online", true, counts, previews));
            clientMenu.getSlot(0).set(ItemStack.EMPTY);
            test.assertTrue(clientMenu.mePreviewItem(0).is(Items.GOLD_INGOT) && clientMenu.mePreviewCount(0) == 7400,
                    "A vanilla slot update cannot erase the authoritative ME icon or quantity");
            test.succeed();
        } finally {
            database.removeBag(id);
        }
    }
}
