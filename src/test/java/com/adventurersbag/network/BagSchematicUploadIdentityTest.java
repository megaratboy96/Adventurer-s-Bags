package com.adventurersbag.network;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/** Protect renamed saved rooms against content-hash upload collisions. */
class BagSchematicUploadIdentityTest {
    @Test void replacingUsesFormattedLocalFilenameAsLibraryName() {
        assertEquals("Lava Room", BagSchematicUpload.replacementDisplayName("ab_lava_room.nbt"));
        assertEquals("Mekanism Ore Processing", BagSchematicUpload.replacementDisplayName("mekanism_ore_processing.nbt"));
        assertEquals("Updated Factory", BagSchematicUpload.replacementDisplayName("updated_factory.nbt"));
    }

    @Test void distinctUploadsOfSameFileGetDistinctIdentifiers() {
        UUID owner = UUID.fromString("f3e36a55-128b-4225-a952-8ebcbd23f0a4");
        var first = BagSchematicUpload.newUploadId(owner);
        var second = BagSchematicUpload.newUploadId(owner);
        assertNotEquals(first, second);
        assertEquals("adventurersbag", first.getNamespace());
        assertTrue(first.getPath().startsWith("uploads/f3e36a55128b4225a9528ebcbd23f0a4/"));
    }
}
