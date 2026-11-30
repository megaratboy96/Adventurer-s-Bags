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

class FilteredBagSwapTest {
    @BeforeAll static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private record Fixture(BagWorldData database, UUID bagId) { }
    private Fixture fixture(boolean expanded) {
        BagWorldData database = new BagWorldData();
        UUID id = UUID.randomUUID();
        assertTrue(database.registerBag(new BagRecord(id, UUID.randomUUID(), null,
                new LogicalInventory(expanded))));
        return new Fixture(database, id);
    }

    @Test void differentMatchingLogsSwapWithoutLosingEitherStack() {
        Fixture f = fixture(false);
        assertTrue(f.database.replaceVanillaSlot(f.bagId, 7, new ItemStack(Items.OAK_LOG, 64)));
        ItemStack cursor = new ItemStack(Items.ACACIA_LOG, 32);
        ItemStack result = FilteredBagSwap.exchange(f.database, f.bagId, 7, cursor,
                item -> item.getHoverName().getString().toLowerCase(java.util.Locale.ROOT).contains("log"));
        assertNotNull(result);
        assertEquals(Items.OAK_LOG, result.getItem());
        assertEquals(64, result.getCount());
        assertEquals(Items.ACACIA_LOG, f.database.getItemStack(f.bagId, 7).getItem());
        assertEquals(32, f.database.getLogicalCount(f.bagId, 7));
        assertEquals(32, cursor.getCount(), "Caller controls cursor state only after successful commit");
    }

    @Test void nonMatchingReplacementDoesNotTouchStorage() {
        Fixture f = fixture(false);
        assertTrue(f.database.replaceVanillaSlot(f.bagId, 0, new ItemStack(Items.OAK_LOG, 23)));
        assertNull(FilteredBagSwap.exchange(f.database, f.bagId, 0, new ItemStack(Items.DIAMOND),
                item -> item.getHoverName().getString().toLowerCase(java.util.Locale.ROOT).contains("log")));
        assertEquals(23, f.database.getLogicalCount(f.bagId, 0));
        assertEquals(Items.OAK_LOG, f.database.getItemStack(f.bagId, 0).getItem());
    }

    @Test void oversizedLogicalStackNeverExchangesOnlyItsPreview() {
        Fixture f = fixture(true);
        assertTrue(f.database.replaceVanillaSlot(f.bagId, 0, new ItemStack(Items.OAK_LOG, 64)));
        assertTrue(f.database.insertIntoSlot(f.bagId, 0,
                new ItemStack(Items.OAK_LOG, 1)).isEmpty());
        assertEquals(65, f.database.getLogicalCount(f.bagId, 0));
        assertNull(FilteredBagSwap.exchange(f.database, f.bagId, 0,
                new ItemStack(Items.ACACIA_LOG, 32), item -> true));
        assertEquals(65, f.database.getLogicalCount(f.bagId, 0));
        assertEquals(Items.OAK_LOG, f.database.getItemStack(f.bagId, 0).getItem());
    }

    @Test void swordAndFortyEightShulkerShellsSwapBothWaysWithoutChangingComponents() {
        Fixture f = fixture(true);
        var sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.setDamageValue(27);
        assertTrue(f.database.replaceVanillaSlot(f.bagId, 0, sword));
        var displaced = FilteredBagSwap.exchange(f.database, f.bagId, 0,
                new ItemStack(Items.SHULKER_SHELL, 48), item -> true);
        assertNotNull(displaced);
        assertEquals(Items.DIAMOND_SWORD, displaced.getItem());
        assertEquals(1, displaced.getCount());
        assertEquals(27, displaced.getDamageValue());
        assertEquals(48, f.database.getLogicalCount(f.bagId, 0));
        var shells = FilteredBagSwap.exchange(f.database, f.bagId, 0, displaced, item -> true);
        assertNotNull(shells);
        assertEquals(Items.SHULKER_SHELL, shells.getItem());
        assertEquals(48, shells.getCount());
        assertEquals(27, f.database.getItemStack(f.bagId, 0).getDamageValue());
    }

    @Test void emptyTargetAndSameItemAreNotSwaps() {
        Fixture f = fixture(false);
        assertNull(FilteredBagSwap.exchange(f.database, f.bagId, 0,
                new ItemStack(Items.OAK_LOG, 12), item -> true));
        assertTrue(f.database.replaceVanillaSlot(f.bagId, 0, new ItemStack(Items.OAK_LOG, 4)));
        assertNull(FilteredBagSwap.exchange(f.database, f.bagId, 0,
                new ItemStack(Items.OAK_LOG, 12), item -> true));
        assertEquals(4, f.database.getLogicalCount(f.bagId, 0));
    }
}
