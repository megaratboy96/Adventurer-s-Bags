package com.adventurersbag.treasure;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TreasureRegistryTest {
    @Test void starterTreasureRoomNeedsNoChestRegistration() {
        var registry=new TreasureRegistry();
        assertEquals(java.util.Set.of(TreasureRegistry.roomKey(1,1)),registry.rooms());
        assertTrue(registry.positions().isEmpty());
    }
    @Test void multipleLegacyTreasureDesignationsRemainAvailableForTagMigration() {
        var registry=new TreasureRegistry();registry.markRoom(-2,3);
        var restored=TreasureRegistry.load(registry.save(new CompoundTag(),null),null);
        assertTrue(restored.rooms().contains(TreasureRegistry.roomKey(1,1)));
        assertTrue(restored.rooms().contains(TreasureRegistry.roomKey(-2,3)));
    }
    @Test void oldRegistryLoadsWithAutomaticStarterRoom() {
        var tag=new CompoundTag();tag.putInt("Version",1);tag.put("Containers",new net.minecraft.nbt.ListTag());
        assertTrue(TreasureRegistry.load(tag,null).rooms().contains(TreasureRegistry.roomKey(1,1)));
    }
    @Test void roundTripAndRemove() {
        var registry=new TreasureRegistry();
        var pos=new BlockPos(-18,64,33);
        assertTrue(registry.register(pos));
        assertFalse(registry.register(pos));
        var restored=TreasureRegistry.load(registry.save(new CompoundTag(),null),null);
        assertEquals(registry.positions(),restored.positions());
        assertTrue(restored.remove(pos));
        assertTrue(restored.positions().isEmpty());
    }
    @Test void rejectsCorruptRegistry() {
        assertThrows(IllegalStateException.class,()->TreasureRegistry.load(new CompoundTag(),null));
    }
    @Test void boundsRegistrationAndProtectsSnapshot() {
        var registry=new TreasureRegistry();
        for(int i=0;i<256;i++) assertTrue(registry.register(new BlockPos(i,64,0)));
        assertFalse(registry.register(new BlockPos(257,64,0)));
        assertThrows(UnsupportedOperationException.class,()->registry.positions().clear());
        assertEquals(256,registry.positions().size());
    }
}
