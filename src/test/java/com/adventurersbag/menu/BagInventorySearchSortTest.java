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

/** Search/sort never changes persisted slot positions or logical counts. */
class BagInventorySearchSortTest {
    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }
    private static BagWorldData database(UUID id) {
        BagWorldData db=new BagWorldData();
        assertTrue(db.registerBag(new BagRecord(id,UUID.randomUUID(),null,new LogicalInventory(false))));
        return db;
    }
    @Test void searchFindsOnlyMatchingRealSlots() {
        UUID id=UUID.randomUUID();
        BagWorldData db=database(id);
        assertTrue(db.replaceVanillaSlot(id,12,new ItemStack(Items.OBSIDIAN,32)));
        assertTrue(db.replaceVanillaSlot(id,31,new ItemStack(Items.DIAMOND,12)));
        ReadOnlyBagPage page=new ReadOnlyBagPage(db,id,UUID.randomUUID(),0);
        page.setInventoryView("obs",0);
        assertEquals(1,page.getViewSlotCount(), "Only original matching slots are shown");
        assertEquals(12,page.logicalSlot(0));
        assertEquals(Items.OBSIDIAN,page.getItem(0).getItem());
        assertEquals(-1,page.logicalSlot(1), "No unrelated empty slot is a filtered destination");
        assertFalse(page.canPlaceItem(0,new ItemStack(Items.DIAMOND)));
        assertFalse(page.canPlaceItem(1,new ItemStack(Items.OBSIDIAN)));
        assertEquals(12,db.getLogicalCount(id,31));
        page.setInventoryView("",0);
        assertEquals(144,page.getViewSlotCount());
        assertEquals(12,page.logicalSlot(12));
    }
    @Test void withdrawnFilteredSlotStaysInPlaceAndCanReceiveItsItemAgain() {
        UUID id = UUID.randomUUID();
        BagWorldData db = database(id);
        assertTrue(db.replaceVanillaSlot(id, 12, new ItemStack(Items.OBSIDIAN, 1)));
        assertTrue(db.replaceVanillaSlot(id, 31, new ItemStack(Items.OBSIDIAN, 20)));
        assertTrue(db.replaceVanillaSlot(id, 42, new ItemStack(Items.DIAMOND, 4)));
        ReadOnlyBagPage page = new ReadOnlyBagPage(db, id, UUID.randomUUID(), 0);
        page.setInventoryView("obs", 0);
        assertEquals(12, page.logicalSlot(0));
        assertEquals(31, page.logicalSlot(1));

        // Simulate withdrawing the final item from the original logical slot.
        assertEquals(1, db.extract(id, 12, 1).getCount());
        page.refreshFromDatabase();
        assertEquals(12, page.logicalSlot(0), "Empty matching slot must not disappear");
        assertTrue(page.getItem(0).isEmpty());
        assertEquals(31, page.logicalSlot(1), "Other matches must not shift");
        assertTrue(page.canPlaceItem(0, new ItemStack(Items.OBSIDIAN)));
        assertFalse(page.canPlaceItem(0, new ItemStack(Items.DIAMOND)));

        // Put the item back through the normal visible-slot container interface.
        page.setItem(0, new ItemStack(Items.OBSIDIAN, 1));
        assertEquals(Items.OBSIDIAN, db.getItemStack(id, 12).getItem());
        assertEquals(1, db.getLogicalCount(id, 12));
        assertEquals(31, page.logicalSlot(1));
        assertEquals(4, db.getLogicalCount(id, 42));

        // An explicit new search is the point where the filtered mapping resets.
        page.setInventoryView("obs", 0);
        assertEquals(12, page.logicalSlot(0));
        assertEquals(31, page.logicalSlot(1));
    }

    @Test void filteredSortingKeepsTheEmptiedSlotIdentityUntilViewChanges() {
        UUID id = UUID.randomUUID();
        BagWorldData db = database(id);
        assertTrue(db.replaceVanillaSlot(id, 9, new ItemStack(Items.OBSIDIAN, 2)));
        assertTrue(db.replaceVanillaSlot(id, 24, new ItemStack(Items.OBSIDIAN, 50)));
        ReadOnlyBagPage page = new ReadOnlyBagPage(db, id, UUID.randomUUID(), 0);
        page.setInventoryView("obs", 3);
        assertEquals(24, page.logicalSlot(0));
        assertEquals(9, page.logicalSlot(1));
        assertEquals(50, db.extract(id, 24, 50).getCount());
        page.refreshFromDatabase();
        assertEquals(24, page.logicalSlot(0));
        assertTrue(page.getItem(0).isEmpty());
        assertEquals(9, page.logicalSlot(1));
    }

    @Test void countSortIsOnlyAViewAndPreservesSlotContents() {
        UUID id=UUID.randomUUID();
        BagWorldData db=database(id);
        assertTrue(db.replaceVanillaSlot(id,0,new ItemStack(Items.STONE,2)));
        assertTrue(db.replaceVanillaSlot(id,35,new ItemStack(Items.OBSIDIAN,40)));
        ReadOnlyBagPage page=new ReadOnlyBagPage(db,id,UUID.randomUUID(),0);
        page.setInventoryView("",3);
        assertEquals(35,page.logicalSlot(0));
        assertEquals(0,page.logicalSlot(1));
        assertEquals(40,db.getLogicalCount(id,35));
        assertEquals(2,db.getLogicalCount(id,0));
    }
}
