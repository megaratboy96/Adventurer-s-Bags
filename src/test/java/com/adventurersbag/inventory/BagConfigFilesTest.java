package com.adventurersbag.inventory;

import com.adventurersbag.config.BagConfigFiles;

import com.adventurersbag.inventory.LogicalInventory;
import com.electronwill.nightconfig.core.CommentedConfig;
import net.neoforged.fml.config.IConfigSpec;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class BagConfigFilesTest {
    @BeforeAll static void bootstrap(){SharedConstants.tryDetectVersion();Bootstrap.bootStrap();}
    @BeforeEach void load() throws Exception {
        var values=CommentedConfig.inMemory();BagConfigFiles.SPEC.correct(values);
        // NeoForge seals its loaded-config interface; construct its real in-memory implementation.
        var constructor=Class.forName("net.neoforged.fml.config.LoadedConfig").getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        BagConfigFiles.SPEC.acceptConfig((IConfigSpec.ILoadedConfig)constructor.newInstance(values,null,null));
    }
    @AfterEach void unload(){BagConfigFiles.SPEC.acceptConfig(null);}
    @Test void originalOpDefaultsDoNotRequireManualConfigChanges(){
        assertEquals(Integer.MAX_VALUE,BagConfigFiles.expandedLimit());
        assertEquals(100,BagConfigFiles.REPAIR_INTERVAL.get());
        assertEquals(0,BagConfigFiles.REPAIR_LEVEL_COST.get());
        assertTrue(BagConfigFiles.REPAIR_ENABLED.get());
        assertTrue(com.adventurersbag.crafting.WorkbenchModes.enabled(0));
        assertTrue(com.adventurersbag.crafting.WorkbenchModes.enabled(1));
        assertTrue(BagConfigFiles.hostileTransport());
        assertTrue(BagConfigFiles.BLOCK_LIMITS.get().isEmpty());
        assertTrue(BagConfigFiles.UNCRAFT_RECIPES.get().isEmpty());
        assertTrue(BagConfigFiles.UNCRAFT_ITEMS.get().isEmpty());
    }
    @Test void workbenchModesCanBeDisabledIndependently(){
        BagConfigFiles.UNCRAFT_ENABLED.set(false);
        assertFalse(com.adventurersbag.crafting.WorkbenchModes.enabled(0));
        assertTrue(com.adventurersbag.crafting.WorkbenchModes.enabled(1));
        assertEquals(4,com.adventurersbag.crafting.WorkbenchModes.nextAction(0));
        BagConfigFiles.DISENCHANT_ENABLED.set(false);
        assertFalse(com.adventurersbag.crafting.WorkbenchModes.enabled(1));
        assertEquals(5,com.adventurersbag.crafting.WorkbenchModes.nextAction(0));
    }
    @Test void repairRateUsesConfiguredPercentage(){
        assertEquals(100,BagConfigFiles.REPAIR_INTERVAL.get());
        assertEquals(990,com.adventurersbag.repair.BagRepair.repairedDamage(1000,1000));
        BagConfigFiles.REPAIR_PERCENT.set(2);
        assertEquals(980,com.adventurersbag.repair.BagRepair.repairedDamage(1000,1000));
    }
    @Test void previouslyConfiguredNamesKeepTheirCapacity() {
        var values = CommentedConfig.inMemory();
        values.set("storage.expandedLimit", "SIXTEEN_K");
        BagConfigFiles.SPEC.correct(values);
        assertEquals("SIXTEEN_K", values.get("storage.expandedLimit"));
        BagConfigFiles.EXPANDED_LIMIT.set("SIXTEEN_K");
        assertEquals(16384, BagConfigFiles.expandedLimit());
    }

    @Test void loweringCapacityNeverErasesExistingCountsOrBlocksWithdrawal(){
        BagConfigFiles.EXPANDED_LIMIT.set(Integer.MAX_VALUE);
        var bag=new LogicalInventory(true);bag.restoreSlot(0,new ItemStack(Items.COBBLESTONE),20000);
        BagConfigFiles.EXPANDED_LIMIT.set(4096);
        assertEquals(4096,bag.getSlotCapacity(new ItemStack(Items.COBBLESTONE)));
        assertEquals(64,bag.insertIntoSlot(0,new ItemStack(Items.COBBLESTONE,64)).getCount());
        assertEquals(20000,bag.copy().getLogicalCount(0));
        var restored=new LogicalInventory(true);restored.restoreSlot(0,new ItemStack(Items.COBBLESTONE),20000);
        assertEquals(64,restored.extract(0,64).getCount());assertEquals(19936,restored.getLogicalCount(0));
    }
    @Test void exactSlotLimitAndRecipeExclusionsAreEnforced(){
        BagConfigFiles.EXPANDED_LIMIT.set(10000);
        var bag=new LogicalInventory(true);bag.restoreSlot(0,new ItemStack(Items.COBBLESTONE),9999);
        assertEquals(63,bag.insertIntoSlot(0,new ItemStack(Items.COBBLESTONE,64)).getCount());
        assertEquals(10000,bag.getLogicalCount(0));
        BagConfigFiles.UNCRAFT_RECIPES.set(java.util.List.of("minecraft:oak_planks"));
        BagConfigFiles.UNCRAFT_ITEMS.set(java.util.List.of("minecraft:diamond_sword"));
        assertTrue(BagConfigFiles.excludedRecipe("minecraft:oak_planks","minecraft:oak_planks"));
        assertTrue(BagConfigFiles.excludedRecipe("mod:custom_sword","minecraft:diamond_sword"));
        assertFalse(BagConfigFiles.excludedRecipe("minecraft:stick","minecraft:stick"));
        assertTrue(BagConfigFiles.hostileTransport());
        BagConfigFiles.HOSTILE_TRANSPORT.set(false);assertFalse(BagConfigFiles.hostileTransport());
    }

    @Test void bulkFillRespectsSlotLimitsWithoutOverflowOrReplacingContents() {
        var bag = new LogicalInventory(3, true);
        var stone = new ItemStack(Items.COBBLESTONE);
        bag.restoreSlot(0, stone, Integer.MAX_VALUE - 2);
        bag.restoreSlot(1, new ItemStack(Items.DIAMOND), 1);

        assertEquals(Integer.MAX_VALUE + 2L, bag.insertQuantity(stone, Long.MAX_VALUE));
        assertEquals(Integer.MAX_VALUE, bag.getLogicalCount(0));
        assertEquals(1, bag.getLogicalCount(1));
        assertTrue(bag.getItemStack(1).is(Items.DIAMOND));
        assertEquals(Integer.MAX_VALUE, bag.getLogicalCount(2));

        BagConfigFiles.EXPANDED_LIMIT.set(4096);
        assertEquals(4095, bag.insertQuantity(new ItemStack(Items.DIAMOND), Long.MAX_VALUE));
        assertEquals(Integer.MAX_VALUE, bag.getLogicalCount(0));
        assertEquals(4096, bag.getLogicalCount(1));

        var standard = new LogicalInventory(2, false);
        assertEquals(128, standard.insertQuantity(stone, 1000));
    }
}
