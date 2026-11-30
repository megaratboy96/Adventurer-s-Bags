package com.adventurersbag.rooms;

import com.adventurersbag.dimension.StarterRoomPreview;
import java.io.ByteArrayInputStream;
import java.util.zip.ZipInputStream;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class Ae2RoomProvisioningTest {
    @Test void lodgeVaultHasTheRequiredDevicesAndSeparateExtendedDrive() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var id = ResourceLocation.parse("adventurers_lodge_me:rooms/me_vault");
        assertTrue(Ae2RoomProvisioning.appliesTo(id));
        assertFalse(Ae2RoomProvisioning.appliesTo(ResourceLocation.parse("other_pack:rooms/storage")));
        CompoundTag root = null;
        try (var zip = new ZipInputStream(getClass().getResourceAsStream("/room-packs/adventurers-lodge-me.zip"))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.getName().equals("data/adventurers_lodge_me/structure/rooms/me_vault.nbt")) {
                    root = NbtIo.readCompressed(new ByteArrayInputStream(zip.readAllBytes()), NbtAccounter.unlimitedHeap());
                    break;
                }
            }
        }
        assertNotNull(root);
        assertEquals("N E S W", StarterRoomPreview.entrances(StarterRoomPreview.inspect(root, 0)));
        var water = new CompoundTag();
        water.putString("id", "extendedae:infinity_water_cell");
        water.putInt("count", 1);
        Ae2RoomProvisioning.populate(root, List.of(water), "extendedae:ex_drive");
        var palette = root.getList("palette", Tag.TAG_COMPOUND);
        int anchors = 0;
        int interfaces = 0;
        int extendedDrives = 0;
        for (var value : root.getList("blocks", Tag.TAG_COMPOUND)) {
            var block = (CompoundTag) value;
            var name = palette.getCompound(block.getInt("state")).getString("Name");
            var inventory = block.getCompound("nbt").getCompound("inv");
            if (name.equals("ae2:spatial_anchor")) anchors++;
            if (name.equals("ae2:interface")) interfaces++;
            if (name.equals("extendedae:ex_drive")) {
                assertEquals(water, inventory.getCompound("item0"));
                extendedDrives++;
            } else {
                assertTrue(inventory.isEmpty());
            }
        }
        assertEquals(1, anchors);
        assertEquals(1, interfaces);
        assertEquals(1, extendedDrives);
    }
    @Test void baseHasOnlyTwoCells() {
        assertEquals(List.of("ae2:item_storage_cell_256k", "ae2:fluid_storage_cell_256k"), Ae2RoomProvisioning.cells(id -> false));
    }
    @Test void optionalCellsUseHighestRegisteredTierWithoutDuplicates() {
        Set<String> available = Set.of("megacells:item_storage_cell_256m", "megacells:fluid_storage_cell_256m",
                "enderdrives:tape_disk", "megacells:chemical_storage_cell_256m", "appmek:chemical_storage_cell_256k",
                "appflux:fe_256m_cell", "appflux:fe_64k_cell");
        assertEquals(List.of("megacells:item_storage_cell_256m", "megacells:fluid_storage_cell_256m",
                "enderdrives:tape_disk", "megacells:chemical_storage_cell_256m", "appflux:fe_256m_cell"), Ae2RoomProvisioning.cells(available::contains));
    }
    @Test void smallerOptionalCellsWorkWithoutMegaCells() {
        Set<String> available = Set.of("appmek:chemical_storage_cell_256k", "appflux:fe_64k_cell");
        assertEquals(List.of("ae2:item_storage_cell_256k", "ae2:fluid_storage_cell_256k",
                "appmek:chemical_storage_cell_256k", "appflux:fe_64k_cell"), Ae2RoomProvisioning.cells(available::contains));
    }
    @Test void templateProvisioningClearsOldCellsAndDoesNotModifyInputStacks() throws Exception {
        try (var stream = getClass().getResourceAsStream("/data/adventurersbag/structure/rooms/full/ae2.nbt")) {
            var root = NbtIo.readCompressed(stream, NbtAccounter.unlimitedHeap());
            var stack = new CompoundTag(); stack.putString("id", "enderdrives:tape_disk"); stack.putInt("count", 1);
            Ae2RoomProvisioning.populate(root, List.of(stack));
            int cells = 0;
            for (var value : root.getList("blocks", Tag.TAG_COMPOUND))
                {
                var inventory = ((CompoundTag)value).getCompound("nbt").getCompound("inv");
                for (String key : inventory.getAllKeys()) {
                    assertEquals("item0", key);
                    assertEquals(stack, inventory.getCompound(key));
                    cells++;
                }
            }
            assertEquals(1, cells); assertFalse(stack.contains("Slot")); assertFalse(stack.contains("components"));
        }
    }
}
