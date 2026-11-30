package com.adventurersbag.rooms;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.adventurersbag.rooms.BagRoomTags.Role.*;

class BagRoomTagsTest {
    @Test void freshlyPlacedAe2RoomPersistsAsASecondTreasureRoom(){
        var tags=new BagRoomTags();tags.generated(1,2,AE2);
        assertTrue(tags.rooms(TREASURE).contains(BagRoomTags.key(1,1)));assertTrue(tags.rooms(TREASURE).contains(BagRoomTags.key(1,2)));
        var loaded=BagRoomTags.load(tags.save(new CompoundTag(),null),null);
        assertEquals(2,loaded.rooms(TREASURE).size());assertTrue(loaded.has(1,2,AE2));assertTrue(loaded.has(1,2,TREASURE));
    }
    @Test void defaultsAreSemanticTagsAndTreasureCanBeAddedToManyRooms(){
        var tags=new BagRoomTags();assertTrue(tags.has(0,0,BEDROOM));assertTrue(tags.has(1,1,TREASURE));
        assertEquals("Room tag saved.",tags.change(-1,0,TREASURE,true,false));assertEquals(2,tags.rooms(TREASURE).size());
    }
    @Test void bedroomMustBeUntaggedBeforeMovingAndDoesNotReappearOnReload(){
        var tags=new BagRoomTags();assertNotEquals("Room tag saved.",tags.change(2,2,BEDROOM,true,false));
        tags.change(0,0,BEDROOM,false,false);assertEquals("Room tag saved.",tags.change(2,2,BEDROOM,true,false));
        var restored=BagRoomTags.load(tags.save(new CompoundTag(),null),null);
        assertFalse(restored.has(0,0,BEDROOM));assertTrue(restored.has(2,2,BEDROOM));assertEquals(1,restored.rooms(BEDROOM).size());
    }
    @Test void ae2IsUniqueEntitledTreasureAndTheDefaultDestination(){
        var tags=new BagRoomTags();assertNotEquals("Room tag saved.",tags.change(2,2,AE2,true,false));
        assertEquals("Room tag saved.",tags.change(2,2,AE2,true,true));assertTrue(tags.ae2Purchased());assertTrue(tags.has(2,2,TREASURE));
        assertEquals(BagRoomTags.key(2,2),tags.defaultStorage());assertNotEquals("Room tag saved.",tags.change(3,3,AE2,true,true));
        assertNotEquals("Room tag saved.",tags.change(2,2,TREASURE,false,false));
        tags.change(2,2,AE2,false,false);assertTrue(tags.ae2Purchased());assertEquals("Room tag saved.",tags.change(3,3,AE2,true,false));
    }
    @Test void relocatedStarterRolesAndTreasurePrioritySurviveReload() {
        var tags = new BagRoomTags();
        var template = net.minecraft.resources.ResourceLocation.parse("adventurersbag:test");
        tags.configureStarter(java.util.List.of(
                new com.adventurersbag.dimension.BagInteriorData.Choice("bedroom", template, 64, 1, 1),
                new com.adventurersbag.dimension.BagInteriorData.Choice("treasure", template, 64, 1, 0),
                new com.adventurersbag.dimension.BagInteriorData.Choice("workshop", template, 64, 0, 1),
                new com.adventurersbag.dimension.BagInteriorData.Choice("treasure", template, 64, 0, 0)));
        var restored = BagRoomTags.load(tags.save(new CompoundTag(), null), null);
        assertTrue(restored.has(1, 1, BEDROOM));
        assertTrue(restored.has(0, 1, WORKSHOP));
        assertTrue(restored.has(0, 0, TREASURE));
        assertEquals(BagRoomTags.key(1, 0), restored.defaultStorage());
    }

    @Test void pendingPurchaseNeverGrantsUpgradeAndRoleFlagsPersist(){
        var tags=new BagRoomTags();tags.change(2,2,AE2,true,false);assertFalse(tags.ae2Purchased());assertFalse(tags.has(2,2,AE2));
        var saved=tags.save(new CompoundTag(),null);var restored=BagRoomTags.load(saved,null);
        assertEquals(tags.flags(0,0),restored.flags(0,0));assertThrows(IllegalStateException.class,()->BagRoomTags.load(new CompoundTag(),null));
    }
}
