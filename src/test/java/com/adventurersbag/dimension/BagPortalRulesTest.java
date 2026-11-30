package com.adventurersbag.dimension;

import com.adventurersbag.data.BagRecord;
import com.adventurersbag.data.BagWorldData;
import com.adventurersbag.inventory.LogicalInventory;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BagPortalRulesTest {
    @Test void portalRulesOnlyApplyToRegisteredBagDimensions() {
        var data = new BagWorldData();
        var id = UUID.randomUUID();
        var dimension = BagDimensions.idFor(id);
        assertFalse(BagWorldRules.isBagDimension(data, dimension));
        assertTrue(data.registerBag(new BagRecord(id, UUID.randomUUID(), dimension, new LogicalInventory(false))));
        assertTrue(BagWorldRules.isBagDimension(data, dimension));
        assertFalse(BagWorldRules.isBagDimension(data, Level.OVERWORLD.location()));
        assertFalse(BagWorldRules.isBagDimension(data, Level.NETHER.location()));
        assertFalse(BagWorldRules.isBagDimension(data, Level.END.location()));
        assertFalse(BagWorldRules.isBagDimension(data, ResourceLocation.parse("anothermod:pocket_dimension")));
        data.removeBag(id);
        assertFalse(BagWorldRules.isBagDimension(data, dimension));
    }

    @Test void earlyStartupDoesNotRequireAnInitializedDatabase() {
        assertFalse(BagWorldRules.isBagDimension(null, Level.OVERWORLD.location()));
        assertFalse(BagWorldRules.isBagDimension(null, BagDimensions.idFor(UUID.randomUUID())));
    }
}
