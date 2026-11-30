package com.adventurersbag.dimension;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class RoomPurchaseOrderTest {
    @Test void generationOrderSurvivesReloadAndDuplicateReceiptsCannotReorderRooms(){
        var data=new BagExpansionRoomsData();data.markGenerated(8,0);data.markGenerated(-2,0);data.markGenerated(4,0);
        assertFalse(data.markGenerated(8,0));var order=data.purchaseOrder();
        var restored=BagExpansionRoomsData.load(data.save(new CompoundTag(),null),null);
        assertEquals(order,restored.purchaseOrder());assertNotEquals(order,order.stream().sorted().toList());
        restored.markGenerated(1,3);assertEquals(4,restored.purchaseOrder().size());assertEquals(order,restored.purchaseOrder().subList(0,3));
    }
}
