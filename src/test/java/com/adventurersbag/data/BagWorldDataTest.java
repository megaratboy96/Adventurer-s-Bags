package com.adventurersbag.data;

import com.adventurersbag.inventory.LogicalInventory;
import com.adventurersbag.inventory.LogicalInventorySerializer;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BagWorldDataTest {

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
    void saleAndRestoreKeepTheOriginalPurchasePriceAcrossSaves() {
        var refunds = new BagRefundData();
        var bag = UUID.randomUUID();
        var price = new com.adventurersbag.menu.BagShopPrices.Price(
                net.minecraft.resources.ResourceLocation.withDefaultNamespace("diamond"), 3);
        refunds.purchased(bag, price);
        assertTrue(refunds.sold(bag));

        var saved = BagRefundData.load(refunds.save(new CompoundTag(), registries), registries);
        assertEquals(price, saved.restorePrice(bag));
        var restored = UUID.randomUUID();
        saved.restoredWithPayment(bag, restored);
        assertNull(saved.restorePrice(bag));
        assertEquals(price, saved.refundPrice(restored));
    }

    @Test
    void freeBagStaysNonrefundableAcrossSaves() {
        var refunds = new BagRefundData();
        var bag = UUID.randomUUID();
        refunds.issuedForFree(bag);
        var saved = BagRefundData.load(refunds.save(new CompoundTag(), registries), registries);
        assertFalse(saved.sold(bag));
    }

    @Test
    void giftKeepsBagIdentityAndResetsPermissionsWhenClaimed() {
        var bag = UUID.randomUUID();
        var owner = UUID.randomUUID();
        var recipient = UUID.randomUUID();
        var guest = UUID.randomUUID();
        var original = new BagWorldData();
        var record = createRecord(bag, owner, Items.DIAMOND, 32);
        assertTrue(original.registerBag(record));
        assertTrue(original.setGuest(bag, owner, guest, BagWorldData.Access.BUILD));
        assertFalse(original.setGuest(bag, guest, recipient, BagWorldData.Access.BUILD));
        assertTrue(original.beginGift(bag, owner, recipient));

        var restored = BagWorldData.load(original.save(new CompoundTag(), registries), registries);
        assertEquals(bag, restored.nextGift(recipient));
        assertEquals(BagWorldData.Access.NONE, restored.access(bag, owner));
        assertEquals(BagWorldData.Access.NONE, restored.access(bag, guest));
        assertNull(restored.finishGift(bag, guest, true));
        assertFalse(restored.recoverBag(bag, System.currentTimeMillis()));
        var claimed = restored.finishGift(bag, recipient, true);
        assertNotNull(claimed);
        assertEquals(bag, claimed.getBagId());
        assertEquals(record.getDimensionId(), claimed.getDimensionId());
        assertEquals(record.getRecoveryGeneration() + 1, claimed.getRecoveryGeneration());
        assertEquals(BagWorldData.Access.OWNER, restored.access(bag, recipient));
        assertTrue(restored.guests(bag).isEmpty());
        assertNull(restored.finishGift(bag, recipient, true));
    }

    @Test
    void onlyTheSenderCanCancelAndExistingGuestGrantsResume() {
        var bag = UUID.randomUUID();
        var owner = UUID.randomUUID();
        var recipient = UUID.randomUUID();
        var database = new BagWorldData();
        assertTrue(database.registerBag(createRecord(bag, owner, Items.DIAMOND, 2)));
        assertTrue(database.setGuest(bag, owner, recipient, BagWorldData.Access.VIEW));
        assertTrue(database.beginGift(bag, owner, recipient));
        assertNull(database.finishGift(bag, recipient, false));
        assertNotNull(database.finishGift(bag, owner, false));
        assertEquals(BagWorldData.Access.VIEW, database.access(bag, recipient));
        assertEquals(BagWorldData.Access.OWNER, database.access(bag, owner));
    }

    @Test
    void roundTripsEmptyDatabase() {
        BagWorldData original = new BagWorldData();

        CompoundTag saved = original.save(
                new CompoundTag(),
                registries
        );

        BagWorldData restored = BagWorldData.load(saved, registries);

        assertTrue(restored.getRecords().isEmpty());
        assertFalse(restored.isDirty());
    }

    @Test
    void roundTripsMultipleBagRecords() {
        BagRecord first = createRecord(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Items.DIAMOND,
                32
        );

        BagRecord second = createRecord(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Items.EMERALD,
                16
        );

        CompoundTag saved = createDatabaseTag(first, second);

        BagWorldData restored = BagWorldData.load(saved, registries);

        assertEquals(2, restored.getRecords().size());

        BagRecord restoredFirst = restored.getRecord(first.getBagId());
        BagRecord restoredSecond = restored.getRecord(second.getBagId());

        assertNotNull(restoredFirst);
        assertNotNull(restoredSecond);

        assertEquals(first.getOwnerId(), restoredFirst.getOwnerId());
        assertEquals(second.getOwnerId(), restoredSecond.getOwnerId());

        assertEquals(
                32,
                restoredFirst.getInventory().getLogicalCount(0)
        );

        assertEquals(
                16,
                restoredSecond.getInventory().getLogicalCount(0)
        );
    }

    @Test
    void preservesBagDimensionIds() {
        UUID bagId = UUID.randomUUID();

        BagRecord original = new BagRecord(
                bagId,
                UUID.randomUUID(),
                net.minecraft.resources.ResourceLocation.parse(
                        "adventurersbag:bag_" + bagId
                ),
                new LogicalInventory(false)
        );

        BagWorldData restored = BagWorldData.load(
                createDatabaseTag(original),
                registries
        );

        assertEquals(
                original.getDimensionId(),
                restored.getRecord(bagId).getDimensionId()
        );
    }

    @Test
    void savesDatabaseVersionAndRecordsList() {
        BagRecord record = createRecord(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Items.DIAMOND,
                1
        );

        BagWorldData database = BagWorldData.load(
                createDatabaseTag(record),
                registries
        );

        CompoundTag saved = database.save(
                new CompoundTag(),
                registries
        );

        assertEquals(1, saved.getInt("DataVersion"));
        assertTrue(saved.contains("Records", Tag.TAG_LIST));

        ListTag records = saved.getList("Records", Tag.TAG_COMPOUND);

        assertEquals(1, records.size());
        assertEquals(
                record.getBagId().toString(),
                records.getCompound(0).getString("BagId")
        );
    }

    @Test
    void rejectsUnsupportedDatabaseVersion() {
        CompoundTag saved = createEmptyDatabaseTag();
        saved.putInt("DataVersion", 999);

        assertThrows(
                IllegalArgumentException.class,
                () -> BagWorldData.load(saved, registries)
        );
    }

    @Test
    void rejectsMissingDatabaseVersion() {
        CompoundTag saved = createEmptyDatabaseTag();
        saved.remove("DataVersion");

        assertThrows(
                IllegalArgumentException.class,
                () -> BagWorldData.load(saved, registries)
        );
    }

    @Test
    void rejectsMissingRecordsList() {
        CompoundTag saved = createEmptyDatabaseTag();
        saved.remove("Records");

        assertThrows(
                IllegalArgumentException.class,
                () -> BagWorldData.load(saved, registries)
        );
    }

    @Test
    void rejectsIncorrectRecordsFieldType() {
        CompoundTag saved = new CompoundTag();

        saved.putInt("DataVersion", 1);
        saved.putString("Records", "not a list");

        assertThrows(
                IllegalArgumentException.class,
                () -> BagWorldData.load(saved, registries)
        );
    }

    @Test
    void rejectsRecordsListWithIncorrectElementType() {
        CompoundTag saved = new CompoundTag();
        ListTag records = new ListTag();

        records.add(StringTag.valueOf("not a bag record"));

        saved.putInt("DataVersion", 1);
        saved.put("Records", records);

        assertThrows(
                IllegalArgumentException.class,
                () -> BagWorldData.load(saved, registries)
        );
    }

    @Test
    void rejectsDuplicateBagUuids() {
        UUID duplicateId = UUID.randomUUID();

        BagRecord first = createRecord(
                duplicateId,
                UUID.randomUUID(),
                Items.DIAMOND,
                10
        );

        BagRecord second = createRecord(
                duplicateId,
                UUID.randomUUID(),
                Items.EMERALD,
                20
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> BagWorldData.load(
                        createDatabaseTag(first, second),
                        registries
                )
        );
    }

    @Test
    void rejectsOneDimensionAssignedToMultipleBagRecordsOnLoad() {
        net.minecraft.resources.ResourceLocation shared =
                net.minecraft.resources.ResourceLocation.parse("adventurersbag:shared");
        BagRecord first = new BagRecord(UUID.randomUUID(), UUID.randomUUID(), shared,
                new LogicalInventory(false));
        BagRecord second = new BagRecord(UUID.randomUUID(), UUID.randomUUID(), shared,
                new LogicalInventory(false));

        assertThrows(IllegalArgumentException.class,
                () -> BagWorldData.load(createDatabaseTag(first, second), registries));
    }

    @Test
    void loadedDatabaseStartsClean() {
        BagRecord record = createRecord(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Items.DIAMOND,
                5
        );

        BagWorldData restored = BagWorldData.load(
                createDatabaseTag(record),
                registries
        );

        assertFalse(restored.isDirty());
    }

    @Test
    void returnedRecordsMapCannotBeModified() {
        BagRecord record = createRecord(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Items.DIAMOND,
                5
        );

        BagWorldData database = BagWorldData.load(
                createDatabaseTag(record),
                registries
        );

        Map<UUID, BagRecord> records = database.getRecords();

        assertThrows(
                UnsupportedOperationException.class,
                records::clear
        );

        assertEquals(1, database.getRecords().size());
    }


    @Test
    void registersBagAndRejectsDuplicateId() {
        BagWorldData database = new BagWorldData();

        UUID bagId = UUID.randomUUID();

        BagRecord original = createRecord(
                bagId, UUID.randomUUID(), Items.DIAMOND, 10
        );

        BagRecord duplicate = createRecord(
                bagId, UUID.randomUUID(), Items.EMERALD, 20
        );

        assertTrue(database.registerBag(original));
        assertSame(original, database.getRecord(bagId));
        assertTrue(database.isDirty());

        assertFalse(database.registerBag(duplicate));
        assertSame(original, database.getRecord(bagId));
    }

    @Test
    void rejectsNullBagRegistration() {
        BagWorldData database = new BagWorldData();

        assertThrows(
                NullPointerException.class,
                () -> database.registerBag(null)
        );

        assertTrue(database.getRecords().isEmpty());
        assertFalse(database.isDirty());
    }

    @Test
    void removesExistingBagAndRejectsMissingBag() {
        BagRecord record = createRecord(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Items.DIAMOND,
                10
        );

        BagWorldData database = BagWorldData.load(
                createDatabaseTag(record),
                registries
        );

        assertFalse(database.isDirty());

        assertTrue(database.removeBag(record.getBagId()));
        assertNull(database.getRecord(record.getBagId()));
        assertTrue(database.isDirty());

        BagWorldData emptyDatabase = BagWorldData.load(
                createEmptyDatabaseTag(),
                registries
        );

        assertFalse(emptyDatabase.removeBag(UUID.randomUUID()));
        assertFalse(emptyDatabase.isDirty());
    }

    @Test
    void transfersOwnershipWithoutChangingBagIdentityOrInventory() {
        UUID bagId = UUID.randomUUID();
        UUID originalOwner = UUID.randomUUID();
        UUID newOwner = UUID.randomUUID();

        net.minecraft.resources.ResourceLocation dimension =
                net.minecraft.resources.ResourceLocation.parse(
                        "adventurersbag:bag_" + bagId
                );

        LogicalInventory inventory = new LogicalInventory(false);
        inventory.insert(new ItemStack(Items.DIAMOND, 12));

        BagRecord record = new BagRecord(
                bagId,
                originalOwner,
                dimension,
                inventory
        );

        BagWorldData database = new BagWorldData();

        assertTrue(database.registerBag(record));
        database.setDirty(false);

        assertTrue(database.transferOwnership(bagId, newOwner));

        BagRecord transferred = database.getRecord(bagId);

        assertNotNull(transferred);
        assertEquals(bagId, transferred.getBagId());
        assertEquals(newOwner, transferred.getOwnerId());
        assertEquals(dimension, transferred.getDimensionId());
        assertSame(inventory, transferred.getInventory());
        assertEquals(12, transferred.getInventory().getLogicalCount(0));
        assertTrue(database.isDirty());
    }

    @Test
    void rejectsUnnecessaryOwnershipTransfer() {
        UUID bagId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        BagRecord record = createRecord(
                bagId, ownerId, Items.DIAMOND, 5
        );

        BagWorldData database = BagWorldData.load(
                createDatabaseTag(record),
                registries
        );

        assertFalse(database.transferOwnership(bagId, ownerId));
        assertFalse(database.transferOwnership(UUID.randomUUID(), UUID.randomUUID()));
        assertFalse(database.isDirty());
    }

    @Test
    void assignsDimensionOnlyOnceAndPreservesInventory() {
        UUID bagId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        LogicalInventory inventory = new LogicalInventory(false);
        inventory.insert(new ItemStack(Items.EMERALD, 8));

        BagRecord record = new BagRecord(
                bagId,
                ownerId,
                null,
                inventory
        );

        BagWorldData database = new BagWorldData();

        assertTrue(database.registerBag(record));
        database.setDirty(false);

        net.minecraft.resources.ResourceLocation dimension =
                net.minecraft.resources.ResourceLocation.parse(
                        "adventurersbag:bag_" + bagId
                );

        assertTrue(database.assignDimension(bagId, dimension));

        BagRecord assigned = database.getRecord(bagId);

        assertEquals(dimension, assigned.getDimensionId());
        assertEquals(bagId, assigned.getBagId());
        assertEquals(ownerId, assigned.getOwnerId());
        assertSame(inventory, assigned.getInventory());
        assertEquals(8, assigned.getInventory().getLogicalCount(0));
        assertTrue(database.isDirty());

        BagWorldData alreadyAssigned = BagWorldData.load(
                createDatabaseTag(new BagRecord(
                        bagId, ownerId, dimension, inventory
                )),
                registries
        );

        assertFalse(alreadyAssigned.assignDimension(bagId, dimension));
        assertFalse(alreadyAssigned.assignDimension(
                UUID.randomUUID(), dimension
        ));
        assertFalse(alreadyAssigned.isDirty());
    }

    @Test
    void findsBagByItsExactDimension() {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        net.minecraft.resources.ResourceLocation firstDimension =
                net.minecraft.resources.ResourceLocation.parse("adventurersbag:bag_" + firstId);
        net.minecraft.resources.ResourceLocation secondDimension =
                net.minecraft.resources.ResourceLocation.parse("adventurersbag:bag_" + secondId);
        BagWorldData database = new BagWorldData();
        BagRecord first = new BagRecord(firstId, UUID.randomUUID(), firstDimension,
                new LogicalInventory(false));
        BagRecord second = new BagRecord(secondId, UUID.randomUUID(), secondDimension,
                new LogicalInventory(false));
        database.registerBag(first);
        database.registerBag(second);

        assertEquals(firstId, database.getRecordByDimension(firstDimension).getBagId());
        assertEquals(secondId, database.getRecordByDimension(secondDimension).getBagId());
        assertNull(database.getRecordByDimension(
                net.minecraft.resources.ResourceLocation.parse("adventurersbag:unknown")));
    }

    @Test
    void refusesToAssignOneDimensionToTwoBags() {
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        net.minecraft.resources.ResourceLocation dimension =
                net.minecraft.resources.ResourceLocation.parse("adventurersbag:shared_dimension");
        BagWorldData database = new BagWorldData();
        database.registerBag(new BagRecord(firstId, UUID.randomUUID(), null,
                new LogicalInventory(false)));
        database.registerBag(new BagRecord(secondId, UUID.randomUUID(), null,
                new LogicalInventory(false)));

        assertTrue(database.assignDimension(firstId, dimension));
        assertFalse(database.assignDimension(secondId, dimension));
        assertNull(database.getRecord(secondId).getDimensionId());
    }

    @Test
    void recoveryAdvancesGenerationButPreservesPermanentBagState() {
        UUID bagId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        net.minecraft.resources.ResourceLocation dimension =
                net.minecraft.resources.ResourceLocation.parse("adventurersbag:bag_" + bagId);
        LogicalInventory inventory = new LogicalInventory(false);
        inventory.insert(new ItemStack(Items.DIAMOND, 23));
        BagRecord original = new BagRecord(bagId, ownerId, dimension, inventory,
                100L, 200L, 4, 150L);
        BagWorldData database = new BagWorldData();
        database.registerBag(original);
        database.setDirty(false);

        assertTrue(database.recoverBag(bagId, 300L));
        BagRecord recovered = database.getRecord(bagId);
        assertEquals(bagId, recovered.getBagId());
        assertEquals(ownerId, recovered.getOwnerId());
        assertEquals(dimension, recovered.getDimensionId());
        assertSame(inventory, recovered.getInventory());
        assertEquals(5, recovered.getRecoveryGeneration());
        assertEquals(300L, recovered.getLastRecoveredAt());
        assertEquals(100L, recovered.getCreatedAt());
        assertEquals(200L, recovered.getLastAccessedAt());
        assertTrue(database.isDirty());
    }

    @Test
    void recordsAccessWithoutMovingTimestampBackwards() {
        UUID bagId = UUID.randomUUID();
        BagWorldData database = new BagWorldData();
        database.registerBag(new BagRecord(bagId, UUID.randomUUID(), null,
                new LogicalInventory(false), 10L, 50L, 0, 0L));
        database.setDirty(false);

        assertFalse(database.recordAccess(bagId, 40L));
        assertTrue(database.recordAccess(bagId, 75L));
        assertEquals(75L, database.getRecord(bagId).getLastAccessedAt());
        assertFalse(database.recordAccess(UUID.randomUUID(), 100L));
    }

    @Test
    void ownershipLimitExcludesShopDisplaysAndKeepsPendingGifts() {
        var database = new BagWorldData();
        UUID owner = UUID.randomUUID();
        UUID sender = UUID.randomUUID();
        UUID gift = UUID.randomUUID();
        assertTrue(database.registerShopDisplay(new BagRecord(
                UUID.randomUUID(), owner, null, new LogicalInventory(false))));
        for (int index = 0; index < 5; index++) {
            assertTrue(database.registerBag(new BagRecord(
                    UUID.randomUUID(), owner, null, new LogicalInventory(false))));
        }
        assertFalse(database.registerBag(new BagRecord(
                UUID.randomUUID(), owner, null, new LogicalInventory(false))));

        assertTrue(database.registerBag(new BagRecord(gift, sender, null, new LogicalInventory(false))));
        assertTrue(database.beginGift(gift, sender, owner));
        assertNull(database.finishGift(gift, owner, true));
        assertEquals(gift, database.nextGift(owner));

        var freed = database.getRecordsForOwner(owner).stream()
                .filter(record -> !database.isShopDisplay(record.getBagId())).findFirst().orElseThrow();
        assertTrue(database.removeBag(freed.getBagId()));
        assertEquals(owner, database.finishGift(gift, owner, true).getOwnerId());
        assertFalse(database.canAcquireBag(owner));
    }

    @Test
    void listsAllBagsForOwner() {
        UUID owner = UUID.randomUUID();
        BagWorldData database = new BagWorldData();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        database.registerBag(new BagRecord(first, owner, null, new LogicalInventory(false)));
        database.registerBag(new BagRecord(second, owner, null, new LogicalInventory(false)));
        database.registerBag(new BagRecord(UUID.randomUUID(), UUID.randomUUID(), null,
                new LogicalInventory(false)));

        assertEquals(2, database.getRecordsForOwner(owner).size());
        assertThrows(UnsupportedOperationException.class,
                () -> database.getRecordsForOwner(owner).clear());
    }

    @Test
    void insertsItemsAndReturnsRemainderForMissingBag() {
        BagRecord record = createRecord(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Items.DIAMOND,
                10
        );

        BagWorldData database = BagWorldData.load(
                createDatabaseTag(record),
                registries
        );

        ItemStack input = new ItemStack(Items.DIAMOND, 5);

        ItemStack remainder = database.insert(record.getBagId(), input);

        assertTrue(remainder.isEmpty());
        assertEquals(5, input.getCount());
        assertEquals(15, database.getRecord(
                record.getBagId()
        ).getInventory().getLogicalCount(0));
        assertTrue(database.isDirty());

        BagWorldData missingBagDatabase = BagWorldData.load(
                createEmptyDatabaseTag(),
                registries
        );

        ItemStack missingBagInput = new ItemStack(Items.EMERALD, 7);

        ItemStack missingBagRemainder = missingBagDatabase.insert(
                UUID.randomUUID(),
                missingBagInput
        );

        assertEquals(7, missingBagRemainder.getCount());
        assertNotSame(missingBagInput, missingBagRemainder);
        assertEquals(7, missingBagInput.getCount());
        assertFalse(missingBagDatabase.isDirty());
    }

    @Test
    void extractsItemsAndMarksDatabaseDirty() {
        BagRecord record = createRecord(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Items.DIAMOND,
                20
        );

        BagWorldData database = BagWorldData.load(
                createDatabaseTag(record),
                registries
        );

        ItemStack extracted = database.extract(
                record.getBagId(),
                0,
                8
        );

        assertEquals(Items.DIAMOND, extracted.getItem());
        assertEquals(8, extracted.getCount());
        assertEquals(12, database.getRecord(
                record.getBagId()
        ).getInventory().getLogicalCount(0));
        assertTrue(database.isDirty());

        BagWorldData missingBagDatabase = BagWorldData.load(
                createEmptyDatabaseTag(),
                registries
        );

        assertTrue(missingBagDatabase.extract(
                UUID.randomUUID(), 0, 8
        ).isEmpty());

        assertFalse(missingBagDatabase.isDirty());
    }

    private static BagRecord createRecord(
            UUID bagId,
            UUID ownerId,
            net.minecraft.world.item.Item item,
            int count
    ) {
        LogicalInventory inventory = new LogicalInventory(false);
        inventory.insert(new ItemStack(item, count));

        return new BagRecord(
                bagId,
                ownerId,
                null,
                inventory
        );
    }

    private static CompoundTag createDatabaseTag(BagRecord... records) {
        BagWorldData database = new BagWorldData();

        ListTag recordList = new ListTag();

        for (BagRecord record : records) {
            recordList.add(
                    BagRecordSerializer.save(record, registries)
            );
        }

        CompoundTag tag = new CompoundTag();
        tag.putInt("DataVersion", 1);
        tag.put("Records", recordList);

        return tag;
    }

    private static CompoundTag createEmptyDatabaseTag() {
        CompoundTag tag = new CompoundTag();

        tag.putInt("DataVersion", 1);
        tag.put("Records", new ListTag());

        return tag;
    }

    @Test
    void extractionNeverReturnsAnOversizedItemStack() {
        UUID bagId = UUID.randomUUID();

        Tag serializedItem = new ItemStack(Items.DIAMOND, 1).save(registries);

        if (!(serializedItem instanceof CompoundTag itemTag)) {
            throw new IllegalStateException("Minecraft returned invalid item NBT.");
        }

        CompoundTag savedSlot = new CompoundTag();
        savedSlot.putInt("Slot", 0);
        savedSlot.putInt("Count", Integer.MAX_VALUE);
        savedSlot.put("Item", itemTag);

        ListTag savedSlots = new ListTag();
        savedSlots.add(savedSlot);

        CompoundTag inventoryTag = new CompoundTag();
        inventoryTag.putInt("DataVersion", 1);
        inventoryTag.putBoolean("ExpandedTreasure", true);
        inventoryTag.putInt("SlotCount", 360);
        inventoryTag.put("Slots", savedSlots);

        LogicalInventory inventory = LogicalInventorySerializer.load(
                inventoryTag,
                registries
        );

        BagRecord record = new BagRecord(
                bagId,
                UUID.randomUUID(),
                null,
                inventory
        );

        BagWorldData database = new BagWorldData();
        assertTrue(database.registerBag(record));
        database.setDirty(false);

        ItemStack extracted = database.extract(
                bagId,
                0,
                Integer.MAX_VALUE
        );

        assertEquals(64, extracted.getCount());
        assertTrue(extracted.getCount() <= extracted.getMaxStackSize());
        assertEquals(
                Integer.MAX_VALUE - 64,
                inventory.getLogicalCount(0)
        );
        assertTrue(database.isDirty());
    }


    @Test
    void partialInsertionReturnsUnacceptedItemsWithoutLosingThem() {
        LogicalInventory inventory = new LogicalInventory(false);

        for (int slot = 0; slot < 143; slot++) {
            ItemStack remainder = inventory.insert(
                    new ItemStack(Items.DIAMOND, 64)
            );
            assertTrue(remainder.isEmpty());
        }

        ItemStack emeraldRemainder = inventory.insert(
                new ItemStack(Items.EMERALD, 60)
        );
        assertTrue(emeraldRemainder.isEmpty());

        BagRecord record = new BagRecord(
                UUID.randomUUID(),
                UUID.randomUUID(),
                null,
                inventory
        );

        BagWorldData database = new BagWorldData();
        assertTrue(database.registerBag(record));
        database.setDirty(false);

        ItemStack remainder = database.insert(
                record.getBagId(),
                new ItemStack(Items.EMERALD, 64)
        );

        assertEquals(60, remainder.getCount());
        assertEquals(64, inventory.getLogicalCount(143));
        assertEquals(9216L, inventory.getTotalCount());
        assertTrue(database.isDirty());
    }

    @Test
    void emptyInsertionDoesNotMarkDatabaseDirty() {
        BagRecord record = createRecord(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Items.DIAMOND,
                32
        );

        BagWorldData database = new BagWorldData();
        assertTrue(database.registerBag(record));
        database.setDirty(false);

        ItemStack remainder = database.insert(
                record.getBagId(),
                ItemStack.EMPTY
        );

        assertTrue(remainder.isEmpty());
        assertEquals(32, record.getInventory().getLogicalCount(0));
        assertFalse(database.isDirty());
    }

}
