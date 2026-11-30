package com.adventurersbag.menu;

import com.adventurersbag.network.BagSchematicUpload;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** Guards action-code stability and the immutable client library snapshot contract. */
class BagSchematicLibraryProtocolTest {
    @Test void actionCodesMustStayDistinct() {
        assertEquals(5, java.util.Set.of(
                BagSchematicUpload.LibraryAction.LIST,
                BagSchematicUpload.LibraryAction.ACTIVATE,
                BagSchematicUpload.LibraryAction.RENAME,
                BagSchematicUpload.LibraryAction.DELETE,
                BagSchematicUpload.LibraryAction.REPLACE).size());
    }

    @Test void libraryEntryHoldsSavedMetadataWithoutRawNbt() {
        var entry = new BagSchematicUpload.LibraryEntry(
                "adventurersbag:uploads/abcdef/template", "Ore Processing", 4, 20, true);
        var snapshot = new BagSchematicUpload.LibrarySnapshot(List.of(entry));
        assertEquals("Ore Processing", snapshot.entries().get(0).name());
        assertEquals(4, snapshot.entries().get(0).anchor());
        assertEquals(20, snapshot.entries().get(0).height());
        assertTrue(snapshot.entries().get(0).active());
    }
}
