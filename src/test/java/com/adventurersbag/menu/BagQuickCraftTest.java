package com.adventurersbag.menu;

import com.adventurersbag.data.BagRecord;
import com.adventurersbag.data.BagWorldData;
import com.adventurersbag.inventory.LogicalInventory;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagQuickCraftTest {
    @BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }

    private static final class Menu extends AbstractContainerMenu {
        final SimpleContainer inventory = new SimpleContainer(36);
        Menu(ReadOnlyBagPage page) {
            super(MenuType.GENERIC_9x6, 1);
            for (int i = 0; i < 54; i++) addSlot(new Slot(page, i, 0, 0));
            for (int i = 9; i < 36; i++) addSlot(new Slot(inventory, i, 0, 0));
            for (int i = 0; i < 9; i++) addSlot(new Slot(inventory, i, 0, 0));
        }
        public boolean stillValid(Player player) { return true; }
        public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
    }
    private record Fixture(BagWorldData db, UUID id, ReadOnlyBagPage page, Menu menu) {}
    private Fixture fixture(boolean expanded) {
        var db = new BagWorldData();
        var id = UUID.randomUUID();
        db.registerBag(new BagRecord(id, UUID.randomUUID(), null, new LogicalInventory(expanded)));
        var page = new ReadOnlyBagPage(db, id, UUID.randomUUID(), 0);
        return new Fixture(db, id, page, new Menu(page));
    }
    private void drag(Fixture f, int type, int... ids) {
        var protocol = new BagQuickCraft();
        protocol.handle(f.menu, f.page, null, -999, AbstractContainerMenu.getQuickcraftMask(0, type), 0);
        for (int id : ids) protocol.handle(f.menu, f.page, null, id, AbstractContainerMenu.getQuickcraftMask(1, type), 0);
        protocol.handle(f.menu, f.page, null, -999, AbstractContainerMenu.getQuickcraftMask(2, type), 0);
    }

    @Test void leftDragSpreadsAcrossBagPlayerInventoryAndHotbarAndKeepsRemainder() {
        var f = fixture(true);
        f.db.replaceVanillaSlot(f.id, 0, new ItemStack(Items.COBBLESTONE, 3));
        f.page.refreshFromDatabase();
        f.menu.inventory.setItem(9, new ItemStack(Items.COBBLESTONE));
        f.menu.setCarried(new ItemStack(Items.COBBLESTONE, 13));
        drag(f, 0, 0, 54, 81);
        assertEquals(7, f.db.getLogicalCount(f.id, 0));
        assertEquals(5, f.menu.inventory.getItem(9).getCount());
        assertEquals(4, f.menu.inventory.getItem(0).getCount());
        assertEquals(1, f.menu.getCarried().getCount());
    }

    @Test void rightDragPlacesOnePerTargetWithoutTouchingOtherItems() {
        var f = fixture(false);
        var sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.setDamageValue(19);
        f.menu.inventory.setItem(10, sword);
        f.menu.setCarried(new ItemStack(Items.SHULKER_SHELL, 5));
        drag(f, 1, 0, 1, 54, 55);
        assertEquals(1, f.db.getLogicalCount(f.id, 0));
        assertEquals(1, f.db.getLogicalCount(f.id, 1));
        assertEquals(1, f.menu.inventory.getItem(9).getCount());
        assertEquals(2, f.menu.getCarried().getCount());
        assertEquals(Items.DIAMOND_SWORD, f.menu.inventory.getItem(10).getItem());
        assertEquals(19, f.menu.inventory.getItem(10).getDamageValue());
    }

    @Test void fullBagSlotLeavesItsShareOnCursorInsteadOfOverfillingOrLosingItems() {
        var f = fixture(false);
        f.db.replaceVanillaSlot(f.id, 0, new ItemStack(Items.COBBLESTONE, 64));
        f.page.refreshFromDatabase();
        f.menu.setCarried(new ItemStack(Items.COBBLESTONE, 4));
        drag(f, 0, 0, 54);
        assertEquals(64, f.db.getLogicalCount(f.id, 0));
        assertEquals(2, f.menu.inventory.getItem(9).getCount());
        assertEquals(2, f.menu.getCarried().getCount());
    }

    @Test void repeatedTargetDoesNotDuplicateAndExpandedCountsStayIntact() {
        var f = fixture(true);
        f.db.insertIntoSlot(f.id, 8, new ItemStack(Items.DIAMOND, 64));
        f.db.insertIntoSlot(f.id, 8, new ItemStack(Items.DIAMOND, 64));
        f.menu.setCarried(new ItemStack(Items.COBBLESTONE, 12));
        drag(f, 0, 0, 0, 54, 54);
        assertEquals(6, f.db.getLogicalCount(f.id, 0));
        assertEquals(6, f.menu.inventory.getItem(9).getCount());
        assertTrue(f.menu.getCarried().isEmpty());
        assertEquals(128, f.db.getLogicalCount(f.id, 8));
    }
}
