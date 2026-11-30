package com.adventurersbag.backup;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BagTapeBackupTest {
    @Test
    void collectsOnlyReferencedTapeItemsIncludingThoseInsideContainers() {
        var tape = UUID.randomUUID();
        var items = new ListTag();
        items.add(stack("enderdrives:tape_disk", tape.toString()));
        items.add(stack("enderdrives:tape_disk", tape.toString()));
        items.add(stack("enderdrives:tape_disk", "invalid"));
        items.add(stack("minecraft:paper", UUID.randomUUID().toString()));
        var chest = new CompoundTag();
        chest.put("Items", items);
        var root = new CompoundTag();
        root.put("Chest", chest);

        var found = new HashSet<UUID>();
        BagTapeBackup.collectReferences(root, found);
        assertEquals(Set.of(tape), found);
    }

    private static CompoundTag stack(String item, String tapeId) {
        var stack = new CompoundTag();
        stack.putString("id", item);
        var custom = new CompoundTag();
        custom.putString("tape_disk_id", tapeId);
        var components = new CompoundTag();
        components.put("minecraft:custom_data", custom);
        stack.put("components", components);
        return stack;
    }
}
