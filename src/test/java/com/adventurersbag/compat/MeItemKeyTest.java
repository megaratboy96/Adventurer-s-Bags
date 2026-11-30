package com.adventurersbag.compat;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MeItemKeyTest {
    @Test void ignoresQuantityAndKeepsComponentIdentity(){
        var one=new ItemStack(Items.DIAMOND,1);var many=new ItemStack(Items.DIAMOND,64);
        assertEquals(new MeItemKey(one),new MeItemKey(many));assertEquals(new MeItemKey(one).hashCode(),new MeItemKey(many).hashCode());
        many.set(DataComponents.CUSTOM_NAME,Component.literal("Special"));assertNotEquals(new MeItemKey(one),new MeItemKey(many));
    }
    @Test void sourceMutationCannotChangeAnExistingKey(){
        var source=new ItemStack(Items.DIAMOND);var key=new MeItemKey(source);
        source.set(DataComponents.CUSTOM_NAME,Component.literal("Renamed"));
        assertEquals(new MeItemKey(new ItemStack(Items.DIAMOND)),key);
    }
}
