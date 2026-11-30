package com.adventurersbag.data;

import com.adventurersbag.inventory.LogicalInventory;
import net.minecraft.resources.ResourceLocation;

import java.util.Objects;
import java.util.UUID;

/**
 * Persistent identity and state for one Adventurer's Bag.
 *
 * The bag UUID is its permanent identity. Ownership and its pocket
 * dimension are separate properties and do not determine that identity.
 * Recovery generations allow a replacement physical item to supersede
 * older copies without changing the bag or its dimension.
 */
public final class BagRecord {

    private final UUID bagId;
    private final UUID ownerId;
    private final ResourceLocation dimensionId;
    private final LogicalInventory inventory;
    private final long createdAt;
    private final long lastAccessedAt;
    private final int recoveryGeneration;
    private final long lastRecoveredAt;

    /** Creates a new bag record using the current system time. */
    public BagRecord(
            UUID bagId,
            UUID ownerId,
            ResourceLocation dimensionId,
            LogicalInventory inventory
    ) {
        this(bagId, ownerId, dimensionId, inventory,
                System.currentTimeMillis(), 0L, 0, 0L);
    }

    /** Creates a bag record with explicit persistent metadata. */
    public BagRecord(
            UUID bagId,
            UUID ownerId,
            ResourceLocation dimensionId,
            LogicalInventory inventory,
            long createdAt,
            long lastAccessedAt,
            int recoveryGeneration,
            long lastRecoveredAt
    ) {
        this.bagId = Objects.requireNonNull(bagId, "bagId");
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
        this.dimensionId = dimensionId;
        this.inventory = Objects.requireNonNull(inventory, "inventory");
        if (createdAt < 0 || lastAccessedAt < 0 || lastRecoveredAt < 0) {
            throw new IllegalArgumentException("Bag timestamps cannot be negative.");
        }
        if (recoveryGeneration < 0) {
            throw new IllegalArgumentException("Recovery generation cannot be negative.");
        }
        this.createdAt = createdAt;
        this.lastAccessedAt = lastAccessedAt;
        this.recoveryGeneration = recoveryGeneration;
        this.lastRecoveredAt = lastRecoveredAt;
    }

    public UUID getBagId() { return bagId; }
    public UUID getOwnerId() { return ownerId; }
    public ResourceLocation getDimensionId() { return dimensionId; }
    public long getCreatedAt() { return createdAt; }
    public long getLastAccessedAt() { return lastAccessedAt; }
    public int getRecoveryGeneration() { return recoveryGeneration; }
    public long getLastRecoveredAt() { return lastRecoveredAt; }

    /** Returns this bag's logical inventory. */
    LogicalInventory getInventory() { return inventory; }
}
