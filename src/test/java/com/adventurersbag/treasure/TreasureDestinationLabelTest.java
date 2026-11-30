package com.adventurersbag.treasure;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class TreasureDestinationLabelTest {
    @Test void destinationUsesOnlyThePlayersRoomName(){
        assertEquals("Wife's Vault",TreasureTransport.destinationLabel("Wife's Vault","A very long bag name",3,-2,true));
        assertEquals("Other Vault",TreasureTransport.destinationLabel("Other Vault","Bag",1,2,false));
    }
    @Test void firstEligibleBagWinsAndOtherBagsAreNeverOverflowDestinations(){
        var a=UUID.randomUUID();var b=UUID.randomUUID();
        var aMe=new TreasureTransport.Destination(0,a,1,2,"ME");var aTreasure=new TreasureTransport.Destination(0,a,1,1,"Vault");
        var bMe=new TreasureTransport.Destination(2,b,0,-1,"Second ME");
        assertEquals(List.of(aMe,aTreasure),TreasureTransport.primaryBagRoute(List.of(aMe,aTreasure,bMe)));
        // Bag choice depends on slot priority even if the supplied room list has been reordered.
        assertEquals(List.of(aMe,aTreasure),TreasureTransport.primaryBagRoute(List.of(bMe,aMe,aTreasure)));
        assertEquals(List.of(bMe),TreasureTransport.primaryBagRoute(List.of(bMe)));
        assertTrue(TreasureTransport.primaryBagRoute(List.of()).isEmpty());
    }
    @Test void ae2ComesFirstThenStarterThenPurchasedRoomsInActualOrder(){
        assertEquals(List.of(9L,0L,8L,2L),TreasureTransport.orderedRooms(Set.of(0L,2L,8L,9L),9L,List.of(8L,9L,2L)));
    }
    @Test void noAe2StillPreservesPurchaseOrder(){assertEquals(List.of(0L,8L,2L),TreasureTransport.orderedRooms(Set.of(0L,2L,8L),null,List.of(8L,2L)));}
}
