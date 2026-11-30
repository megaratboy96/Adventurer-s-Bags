package com.adventurersbag.rooms;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RoomTagStateTest {
    @Test void stateCannotBeReusedAcrossBagMenusOrSelectedRooms(){
        int both=(1<<BagRoomTags.Role.AE2.ordinal())|(1<<BagRoomTags.Role.TREASURE.ordinal());
        var state=new RoomTagPackets.State(7,1,2,both,"AE2 and Treasure");
        assertTrue(state.matches(7,1,2));
        assertFalse(state.matches(8,1,2)); // A different bag can have exactly the same room coordinates.
        assertFalse(state.matches(7,1,1));assertFalse(state.matches(7,2,2));
        assertEquals(both,state.flags());
    }
}
