package com.adventurersbag.backup;

import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BagSophisticatedBackupTest {
    @Test
    void findsBackpackAndLinkedEndpointAcrossItemAndBlockData() {
        var backpack = UUID.randomUUID();
        var group = UUID.randomUUID();
        var itemEndpoint = UUID.randomUUID();
        var blockEndpoint = UUID.randomUUID();

        var item = new CompoundTag();
        item.putString("id", "sophisticatedbackpacks:diamond_backpack");
        var components = new CompoundTag();
        components.putUUID("sophisticatedcore:storage_uuid", backpack);
        var itemLink = new CompoundTag();
        itemLink.putUUID("group_id", group);
        itemLink.putUUID("endpoint_id", itemEndpoint);
        components.put("sophisticatedcore:linked_storage_endpoint", itemLink);
        item.put("components", components);

        var block = new CompoundTag();
        block.putString("id", "sophisticatedstorage:barrel");
        var blockLink = new CompoundTag();
        blockLink.putUUID("groupId", group);
        blockLink.putUUID("endpointId", blockEndpoint);
        block.put("linkedStorageEndpoint", blockLink);

        var list = new ListTag();
        list.add(item);
        list.add(block);
        var root = new CompoundTag();
        root.put("Storage", list);
        var actual = new BagSophisticatedBackup.References();
        actual.scan(root);

        assertEquals(Set.of(backpack), actual.backpacks);
        assertEquals(Set.of(itemEndpoint, blockEndpoint), actual.groups.get(group));
    }
}
