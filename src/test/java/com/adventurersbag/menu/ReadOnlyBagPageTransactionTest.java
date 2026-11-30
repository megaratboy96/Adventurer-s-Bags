package com.adventurersbag.menu;

import com.adventurersbag.data.BagRecord;
import com.adventurersbag.data.BagWorldData;
import com.adventurersbag.inventory.LogicalInventory;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Regression coverage for ordinary slot mutations used by vanilla clicks. */
class ReadOnlyBagPageTransactionTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void liveMenuRejectsSorterWritesToLegalSizePreviews() {
        UUID owner = UUID.randomUUID();
        UUID bag = UUID.randomUUID();
        var db = new BagWorldData();
        assertTrue(db.registerBag(new BagRecord(bag, owner, null, new LogicalInventory(true))));
        assertEquals(1_000_000, db.fillOwnedBag(bag, owner, new ItemStack(Items.COBBLESTONE), 1_000_000));
        var page = new ReadOnlyBagPage(db, bag, owner, 0);
        page.bindMenu();

        page.getItem(0).shrink(64);
        page.setChanged();
        page.setItem(0, ItemStack.EMPTY);
        page.setItem(1, new ItemStack(Items.COBBLESTONE, 64));
        assertTrue(page.removeItemNoUpdate(0).isEmpty());

        assertEquals(1_000_000, db.getLogicalCount(bag, 0));
        assertTrue(db.getItemStack(bag, 1).isEmpty());
    }

    @Test
    void bagToMeDebitsOnlyTheAcceptedLogicalQuantity() {
        UUID owner = UUID.randomUUID();
        UUID bag = UUID.randomUUID();
        var db = new BagWorldData();
        assertTrue(db.registerBag(new BagRecord(bag, owner, null, new LogicalInventory(true))));
        db.fillOwnedBag(bag, owner, new ItemStack(Items.COBBLESTONE), 1_000_000);
        db.fillOwnedBag(bag, owner, new ItemStack(Items.DIAMOND), 1_000_000);
        var network = new com.adventurersbag.compat.MeNetwork() {
            @Override public Object identity() { return this; }
            @Override public java.util.List<Entry> contents() { return java.util.List.of(); }
            @Override public int insert(ItemStack item, boolean simulate) { return 0; }
            @Override public ItemStack extract(ItemStack item, int amount) { return ItemStack.EMPTY; }
            @Override public int insertQuantity(ItemStack item, int count) {
                assertFalse(db.canAutomate(bag), "An ME storage bus cannot feed the transfer back into this bag");
                return Math.min(750_000, count);
            }
        };

        assertEquals(750_000, db.moveToMe(bag, 0, network));
        assertEquals(250_000, db.getLogicalCount(bag, 0));
        assertEquals(1_000_000, db.getLogicalCount(bag, 1));
        assertEquals(1_000_000, db.moveToMe(bag, -1, network));
        assertEquals(0, db.getLogicalCount(bag, 0));
        assertEquals(250_000, db.getLogicalCount(bag, 1));
        assertTrue(db.canAutomate(bag));
    }

    @Test
    void meImportUsesExactVariantAndRejectsUnavailableAmountsWithoutExtracting() {
        UUID owner = UUID.randomUUID();
        UUID bag = UUID.randomUUID();
        var db = new BagWorldData();
        assertTrue(db.registerBag(new BagRecord(bag, owner, null, new LogicalInventory(true))));
        var item = new ItemStack(Items.COBBLESTONE);
        item.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                net.minecraft.network.chat.Component.literal("Selected variant"));
        long[] inMe = {300_000};
        var network = new com.adventurersbag.compat.MeNetwork() {
            @Override public Object identity() { return this; }
            @Override public java.util.List<Entry> contents() { return java.util.List.of(new Entry(item, inMe[0])); }
            @Override public int insert(ItemStack stack, boolean simulate) { return 0; }
            @Override public ItemStack extract(ItemStack stack, int amount) { return ItemStack.EMPTY; }
            @Override public long extractQuantity(ItemStack key, long amount, boolean simulate) {
                assertTrue(ItemStack.isSameItemSameComponents(item, key));
                assertFalse(db.canAutomate(bag));
                long accepted = Math.min(amount, inMe[0]);
                if (!simulate) inMe[0] -= accepted;
                return accepted;
            }
        };
        assertEquals(300_000, db.importFromMe(bag, item, 0, network).maximum());
        assertEquals(0, db.importFromMe(bag, item, 400_000, network).moved());
        assertEquals(300_000, inMe[0]);
        assertEquals(250_000, db.importFromMe(bag, item, 250_000, network).moved());
        assertEquals(50_000, inMe[0]);
        assertEquals(250_000, db.getLogicalCount(bag, 0));
        assertTrue(ItemStack.isSameItemSameComponents(item, db.getItemStack(bag, 0)));
        assertTrue(db.canAutomate(bag));
    }

    @Test
    void maxSlotImportFillsOnlyOneSlotAtATime() {
        UUID bag = UUID.randomUUID();
        var db = new BagWorldData();
        assertTrue(db.registerBag(new BagRecord(bag, UUID.randomUUID(), null, new LogicalInventory(false))));
        assertTrue(db.replaceVanillaSlot(bag, 0, new ItemStack(Items.COBBLESTONE, 10)));
        var item = new ItemStack(Items.COBBLESTONE);
        var network = new com.adventurersbag.compat.MeNetwork() {
            @Override public Object identity() { return this; }
            @Override public java.util.List<Entry> contents() { return java.util.List.of(new Entry(item, Long.MAX_VALUE)); }
            @Override public int insert(ItemStack stack, boolean simulate) { return 0; }
            @Override public ItemStack extract(ItemStack stack, int amount) { return ItemStack.EMPTY; }
            @Override public long extractQuantity(ItemStack key, long amount, boolean simulate) { return amount; }
        };
        assertEquals(54, db.importFromMe(bag, item, 0, network).slotCapacity());
        assertEquals(0, db.importFromMe(bag, item, 55, network, true).moved());
        assertEquals(54, db.importFromMe(bag, item, 54, network, true).moved());
        assertEquals(64, db.getLogicalCount(bag, 0));
        assertEquals(0, db.getLogicalCount(bag, 1));
        assertEquals(64, db.importFromMe(bag, item, 0, network).slotCapacity());
        assertEquals(64, db.importFromMe(bag, item, 64, network, true).moved());
        assertEquals(64, db.getLogicalCount(bag, 1));
        assertEquals(0, db.getLogicalCount(bag, 2));
    }

    @Test
    void rightClickCanPlaceSeveralSinglesInDifferentSlots() {
        UUID bagId = UUID.randomUUID();
        BagWorldData db = new BagWorldData();
        assertTrue(db.registerBag(new BagRecord(bagId, UUID.randomUUID(), null, new LogicalInventory(false))));
        assertTrue(db.replaceVanillaSlot(bagId, 0, new ItemStack(Items.COBBLESTONE, 64)));
        ReadOnlyBagPage page = new ReadOnlyBagPage(db, bagId, UUID.randomUUID(), 0);

        // Simulate taking a stack into the cursor, followed by repeatedly
        // right-clicking several empty slots as vanilla would.
        ItemStack held = page.removeItemNoUpdate(0);
        assertEquals(64, held.getCount());
        for (int slot : new int[]{1, 2, 3, 4}) {
            page.setItem(slot, held.split(1));
            assertEquals(1, db.getLogicalCount(bagId, slot));
        }
        assertEquals(60, held.getCount());
        assertEquals(0, db.getLogicalCount(bagId, 0));
        assertEquals(0, page.getItem(0).getCount());
    }

    @Test
    void inPlaceStackMutationPersistsOnSetChanged() {
        UUID bagId = UUID.randomUUID();
        BagWorldData db = new BagWorldData();
        assertTrue(db.registerBag(new BagRecord(bagId, UUID.randomUUID(), null, new LogicalInventory(false))));
        ReadOnlyBagPage page = new ReadOnlyBagPage(db, bagId, UUID.randomUUID(), 0);
        page.setItem(1, new ItemStack(Items.COBBLESTONE, 32));

        ItemStack live = page.getItem(1);
        live.grow(1);
        page.setChanged();
        assertSame(live, page.getItem(1), "Click-time ItemStack reference should not change");
        assertEquals(33, db.getLogicalCount(bagId, 1));
        assertEquals(33, page.getItem(1).getCount());
    }

    @Test
    void sortOnlyKeepsEmptySlotsWritableWithoutMovingLogicalRecords() {
        UUID bagId = UUID.randomUUID();
        BagWorldData db = new BagWorldData();
        assertTrue(db.registerBag(new BagRecord(bagId, UUID.randomUUID(), null, new LogicalInventory(false))));
        assertTrue(db.replaceVanillaSlot(bagId, 12, new ItemStack(Items.ZOMBIE_HEAD, 1)));
        assertTrue(db.replaceVanillaSlot(bagId, 25, new ItemStack(Items.APPLE, 2)));
        ReadOnlyBagPage page = new ReadOnlyBagPage(db, bagId, UUID.randomUUID(), 0);

        page.setInventoryView("", 1);
        assertFalse(page.isFilteredView(), "Sorting is not a restrictive search");
        assertTrue(page.isSortedView());
        assertEquals(144, page.getViewSlotCount(), "Empty logical slots must remain available");
        assertEquals(Items.APPLE, page.getItem(0).getItem());
        assertEquals(Items.ZOMBIE_HEAD, page.getItem(1).getItem());
        assertTrue(page.canPlaceItem(2, new ItemStack(Items.DIAMOND)));
        int emptyLogicalSlot = page.logicalSlot(2);
        assertTrue(db.getItemStack(bagId, emptyLogicalSlot).isEmpty());

        page.setItem(2, new ItemStack(Items.DIAMOND, 4));
        assertEquals(4, db.getLogicalCount(bagId, emptyLogicalSlot));
        assertEquals(2, db.getLogicalCount(bagId, 25));
        assertEquals(1, db.getLogicalCount(bagId, 12));
        page.refreshFromDatabase();
        assertEquals(Items.APPLE, db.getItemStack(bagId, 25).getItem());
        assertEquals(Items.ZOMBIE_HEAD, db.getItemStack(bagId, 12).getItem());
    }

    @Test
    void searchAllowsReturningMatchesButRejectsOtherItems() {
        UUID bagId = UUID.randomUUID();
        BagWorldData db = new BagWorldData();
        assertTrue(db.registerBag(new BagRecord(bagId, UUID.randomUUID(), null, new LogicalInventory(false))));
        assertTrue(db.replaceVanillaSlot(bagId, 4, new ItemStack(Items.DIAMOND, 9)));
        assertTrue(db.replaceVanillaSlot(bagId, 8, new ItemStack(Items.APPLE, 3)));
        ReadOnlyBagPage page = new ReadOnlyBagPage(db, bagId, UUID.randomUUID(), 0);
        page.setInventoryView("diamond", 1);

        assertTrue(page.isFilteredView());
        assertEquals(1, page.getViewSlotCount(), "A search must expose only matching original slots");
        assertEquals(4, page.logicalSlot(0), "The match must retain its permanent logical slot identity");
        assertEquals(-1, page.logicalSlot(1), "Unrelated empty slots must never become deposit targets");
        assertTrue(page.canPlaceItem(0, new ItemStack(Items.DIAMOND)));
        assertFalse(page.canPlaceItem(0, new ItemStack(Items.APPLE)));
        assertFalse(page.canPlaceItem(1, new ItemStack(Items.DIAMOND)));
        assertEquals(9, page.getItem(0).getCount());

        // Removing the last matching item must not cause its visible slot to
        // disappear or remap to another logical inventory record.
        assertEquals(9, db.extract(bagId, 4, 9).getCount());
        page.refreshFromDatabase();
        assertTrue(page.getItem(0).isEmpty());
        assertEquals(1, page.getViewSlotCount());
        assertEquals(4, page.logicalSlot(0));

        // The previously matching empty slot accepts its original item.
        page.setItem(0, new ItemStack(Items.DIAMOND, 2));
        assertEquals(2, db.getLogicalCount(bagId, 4));
        assertEquals(Items.DIAMOND, page.getItem(0).getItem());

        // An incompatible item cannot overwrite either the restored diamond
        // or an unrelated permanent slot through the filtered page.
        page.setItem(0, new ItemStack(Items.APPLE, 7));
        page.setItem(1, new ItemStack(Items.DIAMOND, 7));
        assertEquals(2, db.getLogicalCount(bagId, 4));
        assertEquals(Items.DIAMOND, db.getItemStack(bagId, 4).getItem());
        assertEquals(3, db.getLogicalCount(bagId, 8));
        assertEquals(Items.APPLE, db.getItemStack(bagId, 8).getItem());
    }

}
