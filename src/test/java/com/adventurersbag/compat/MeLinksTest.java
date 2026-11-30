package com.adventurersbag.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MeLinksTest {
    @Test void roomAndEndpointPersistAndUnlinkDoesNotRemoveDesignation(){
        var links=new MeLinks();links.designate(-2,3);var pos=new BlockPos(-23,64,55);links.link(pos,2);
        var restored=MeLinks.load(links.save(new CompoundTag(),null),null);
        assertTrue(restored.room(-2,3));assertEquals(pos,restored.endpoint());assertEquals(2,restored.side());
        restored.unlink();assertNull(restored.endpoint());assertTrue(restored.room(-2,3));
    }
    @Test void refusesLinkOutsideDedicatedRoomAndCorruptData(){
        var links=new MeLinks();assertThrows(IllegalArgumentException.class,()->links.link(new BlockPos(0,64,0),-1));
        links.designate(0,0);assertThrows(IllegalArgumentException.class,()->links.link(new BlockPos(0,64,0),6));
        assertThrows(IllegalStateException.class,()->MeLinks.load(new CompoundTag(),null));
    }
}
