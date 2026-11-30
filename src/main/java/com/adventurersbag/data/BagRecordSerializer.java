package com.adventurersbag.data;

import com.adventurersbag.inventory.LogicalInventorySerializer;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Serializes individual BagRecord instances using Minecraft NBT. */
public final class BagRecordSerializer {

    private static final int DATA_VERSION = 2;

    private static final String TAG_DATA_VERSION = "DataVersion";
    private static final String TAG_BAG_ID = "BagId";
    private static final String TAG_OWNER_ID = "OwnerId";
    private static final String TAG_DIMENSION_ID = "DimensionId";
    private static final String TAG_INVENTORY = "Inventory";
    private static final String TAG_CREATED_AT = "CreatedAt";
    private static final String TAG_LAST_ACCESSED_AT = "LastAccessedAt";
    private static final String TAG_RECOVERY_GENERATION = "RecoveryGeneration";
    private static final String TAG_LAST_RECOVERED_AT = "LastRecoveredAt";

    private BagRecordSerializer() { }

    public static BagRecord reidentify(BagRecord record, UUID id, UUID owner, ResourceLocation dimension) {
        return new BagRecord(id, owner, dimension, record.getInventory());
    }

    public static CompoundTag save(BagRecord record, HolderLookup.Provider registries) {
        if (record == null) throw new NullPointerException("record");
        if (registries == null) throw new NullPointerException("registries");

        CompoundTag result = new CompoundTag();
        result.putInt(TAG_DATA_VERSION, DATA_VERSION);
        result.putString(TAG_BAG_ID, record.getBagId().toString());
        result.putString(TAG_OWNER_ID, record.getOwnerId().toString());
        if (record.getDimensionId() != null) {
            result.putString(TAG_DIMENSION_ID, record.getDimensionId().toString());
        }
        result.putLong(TAG_CREATED_AT, record.getCreatedAt());
        result.putLong(TAG_LAST_ACCESSED_AT, record.getLastAccessedAt());
        result.putInt(TAG_RECOVERY_GENERATION, record.getRecoveryGeneration());
        result.putLong(TAG_LAST_RECOVERED_AT, record.getLastRecoveredAt());
        result.put(TAG_INVENTORY, LogicalInventorySerializer.save(record.getInventory(), registries));
        return result;
    }

    public static BagRecord load(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag == null) throw new NullPointerException("tag");
        if (registries == null) throw new NullPointerException("registries");

        requireType(tag, TAG_DATA_VERSION, Tag.TAG_INT);
        requireType(tag, TAG_BAG_ID, Tag.TAG_STRING);
        requireType(tag, TAG_OWNER_ID, Tag.TAG_STRING);
        requireType(tag, TAG_INVENTORY, Tag.TAG_COMPOUND);

        int version = tag.getInt(TAG_DATA_VERSION);
        if (version != DATA_VERSION) {
            throw new IllegalArgumentException("Unsupported bag record data version: " + version);
        }

        UUID bagId = parseUuid(tag.getString(TAG_BAG_ID), TAG_BAG_ID);
        UUID ownerId = parseUuid(tag.getString(TAG_OWNER_ID), TAG_OWNER_ID);
        ResourceLocation dimensionId = null;
        if (tag.contains(TAG_DIMENSION_ID)) {
            requireType(tag, TAG_DIMENSION_ID, Tag.TAG_STRING);
            dimensionId = parseDimensionId(tag.getString(TAG_DIMENSION_ID));
        }

        requireType(tag, TAG_CREATED_AT, Tag.TAG_LONG);
        requireType(tag, TAG_LAST_ACCESSED_AT, Tag.TAG_LONG);
        requireType(tag, TAG_RECOVERY_GENERATION, Tag.TAG_INT);
        requireType(tag, TAG_LAST_RECOVERED_AT, Tag.TAG_LONG);

        return new BagRecord(
                bagId, ownerId, dimensionId,
                LogicalInventorySerializer.load(tag.getCompound(TAG_INVENTORY), registries),
                tag.getLong(TAG_CREATED_AT), tag.getLong(TAG_LAST_ACCESSED_AT),
                tag.getInt(TAG_RECOVERY_GENERATION), tag.getLong(TAG_LAST_RECOVERED_AT)
        );
    }

    private static UUID parseUuid(String value, String fieldName) {
        try {
            UUID parsed = UUID.fromString(value);
            if (!parsed.toString().equals(value)) {
                throw new IllegalArgumentException("UUID is not in canonical format.");
            }
            return parsed;
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Invalid UUID in bag record field: " + fieldName, exception);
        }
    }

    private static ResourceLocation parseDimensionId(String value) {
        ResourceLocation parsed = ResourceLocation.tryParse(value);
        if (parsed == null || !parsed.toString().equals(value)) {
            throw new IllegalArgumentException("Invalid or non-canonical pocket dimension ID: " + value);
        }
        return parsed;
    }

    private static void requireType(CompoundTag tag, String key, int expectedType) {
        if (!tag.contains(key, expectedType)) {
            throw new IllegalArgumentException("Missing or incorrectly typed bag record field: " + key);
        }
    }
}
