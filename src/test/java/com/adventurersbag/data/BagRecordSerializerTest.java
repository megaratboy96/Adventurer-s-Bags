package com.adventurersbag.data;

import com.adventurersbag.inventory.LogicalInventory;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BagRecordSerializerTest {

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void initializeRegistries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();

        registries = RegistryAccess.fromRegistryOfRegistries(
                BuiltInRegistries.REGISTRY
        );
    }

    @Test
    void roundTripsBagWithoutDimension() {
        UUID bagId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        LogicalInventory inventory = new LogicalInventory(false);
        inventory.insert(new ItemStack(Items.DIAMOND, 32));

        BagRecord original = new BagRecord(
                bagId,
                ownerId,
                null,
                inventory
        );

        CompoundTag saved = BagRecordSerializer.save(original, registries);
        BagRecord restored = BagRecordSerializer.load(saved, registries);

        assertEquals(bagId, restored.getBagId());
        assertEquals(ownerId, restored.getOwnerId());
        assertNull(restored.getDimensionId());
        assertEquals(144, restored.getInventory().getSlotCount());
        assertEquals(32, restored.getInventory().getLogicalCount(0));
    }

    @Test
    void roundTripsBagWithDimension() {
        UUID bagId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        ResourceLocation dimensionId = ResourceLocation.parse(
                "adventurersbag:bag_" + bagId
        );

        BagRecord original = new BagRecord(
                bagId,
                ownerId,
                dimensionId,
                new LogicalInventory(false)
        );

        CompoundTag saved = BagRecordSerializer.save(original, registries);
        BagRecord restored = BagRecordSerializer.load(saved, registries);

        assertEquals(bagId, restored.getBagId());
        assertEquals(ownerId, restored.getOwnerId());
        assertEquals(dimensionId, restored.getDimensionId());
    }

    @Test
    void roundTripsExpandedInventory() {
        UUID bagId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        LogicalInventory inventory = new LogicalInventory(true);
        inventory.insert(new ItemStack(Items.DIAMOND, 64));

        BagRecord original = new BagRecord(
                bagId,
                ownerId,
                null,
                inventory
        );

        CompoundTag saved = BagRecordSerializer.save(original, registries);
        BagRecord restored = BagRecordSerializer.load(saved, registries);

        assertTrue(restored.getInventory().hasExpandedTreasure());
        assertEquals(360, restored.getInventory().getSlotCount());
        assertEquals(64, restored.getInventory().getLogicalCount(0));
    }

    @Test
    void preservesItemComponents() {
        UUID bagId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        ItemStack namedDiamond = new ItemStack(Items.DIAMOND, 1);

        namedDiamond.set(
                DataComponents.CUSTOM_NAME,
                Component.literal("Persistent Diamond")
        );

        LogicalInventory inventory = new LogicalInventory(false);
        inventory.insert(namedDiamond);

        BagRecord original = new BagRecord(
                bagId,
                ownerId,
                null,
                inventory
        );

        CompoundTag saved = BagRecordSerializer.save(original, registries);
        BagRecord restored = BagRecordSerializer.load(saved, registries);

        assertEquals(
                Component.literal("Persistent Diamond"),
                restored.getInventory()
                        .getItemStack(0)
                        .get(DataComponents.CUSTOM_NAME)
        );
    }

    @Test
    void roundTripsRecoveryAndLifecycleMetadata() {
        UUID bagId = UUID.randomUUID();
        BagRecord original = new BagRecord(
                bagId, UUID.randomUUID(), null, new LogicalInventory(false),
                100L, 200L, 3, 150L
        );

        BagRecord restored = BagRecordSerializer.load(
                BagRecordSerializer.save(original, registries), registries
        );

        assertEquals(100L, restored.getCreatedAt());
        assertEquals(200L, restored.getLastAccessedAt());
        assertEquals(3, restored.getRecoveryGeneration());
        assertEquals(150L, restored.getLastRecoveredAt());
    }

    @Test
    void rejectsVersionOneRecords() {
        CompoundTag legacy = createValidEmptyRecord();
        legacy.putInt("DataVersion", 1);
        assertThrows(IllegalArgumentException.class,
                () -> BagRecordSerializer.load(legacy, registries));
    }

    @Test
    void rejectsMissingMetadataInCurrentVersion() {
        CompoundTag current = createValidEmptyRecord();
        current.remove("RecoveryGeneration");

        assertThrows(IllegalArgumentException.class,
                () -> BagRecordSerializer.load(current, registries));
    }

    @Test
    void rejectsNegativeMetadata() {
        CompoundTag current = createValidEmptyRecord();
        current.putInt("RecoveryGeneration", -1);

        assertThrows(IllegalArgumentException.class,
                () -> BagRecordSerializer.load(current, registries));
    }

    @Test
    void rejectsUnsupportedRecordVersion() {
        CompoundTag saved = createValidEmptyRecord();
        saved.putInt("DataVersion", 999);

        assertThrows(
                IllegalArgumentException.class,
                () -> BagRecordSerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsInvalidBagUuid() {
        CompoundTag saved = createValidEmptyRecord();
        saved.putString("BagId", "not-a-uuid");

        assertThrows(
                IllegalArgumentException.class,
                () -> BagRecordSerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsNonCanonicalBagUuid() {
        CompoundTag saved = createValidEmptyRecord();

        saved.putString(
                "BagId",
                UUID.randomUUID().toString().toUpperCase()
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> BagRecordSerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsInvalidOwnerUuid() {
        CompoundTag saved = createValidEmptyRecord();
        saved.putString("OwnerId", "not-a-uuid");

        assertThrows(
                IllegalArgumentException.class,
                () -> BagRecordSerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsInvalidDimensionId() {
        CompoundTag saved = createValidEmptyRecord();
        saved.putString("DimensionId", "INVALID DIMENSION");

        assertThrows(
                IllegalArgumentException.class,
                () -> BagRecordSerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsIncorrectDimensionFieldType() {
        CompoundTag saved = createValidEmptyRecord();
        saved.putInt("DimensionId", 123);

        assertThrows(
                IllegalArgumentException.class,
                () -> BagRecordSerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsMissingInventory() {
        CompoundTag saved = createValidEmptyRecord();
        saved.remove("Inventory");

        assertThrows(
                IllegalArgumentException.class,
                () -> BagRecordSerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsIncorrectInventoryFieldType() {
        CompoundTag saved = createValidEmptyRecord();
        saved.putString("Inventory", "not inventory data");

        assertThrows(
                IllegalArgumentException.class,
                () -> BagRecordSerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsMissingOwnerUuid() {
        CompoundTag saved = createValidEmptyRecord();
        saved.remove("OwnerId");

        assertThrows(
                IllegalArgumentException.class,
                () -> BagRecordSerializer.load(saved, registries)
        );
    }

    @Test
    void rejectsMissingRecordVersion() {
        CompoundTag saved = createValidEmptyRecord();
        saved.remove("DataVersion");

        assertThrows(
                IllegalArgumentException.class,
                () -> BagRecordSerializer.load(saved, registries)
        );
    }

    private static CompoundTag createValidEmptyRecord() {
        BagRecord record = new BagRecord(
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                new LogicalInventory(false)
        );

        return BagRecordSerializer.save(record, registries);
    }
}
