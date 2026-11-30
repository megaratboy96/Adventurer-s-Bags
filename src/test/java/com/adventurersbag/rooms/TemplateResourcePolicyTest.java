package com.adventurersbag.rooms;

import java.util.List;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TemplateResourcePolicyTest {
    @org.junit.jupiter.api.BeforeAll static void bootstrap(){net.minecraft.SharedConstants.tryDetectVersion();net.minecraft.server.Bootstrap.bootStrap();}
    @Test void freshContainerDataHasNoCopiedContentsOrLootAndKeepsCorrectType(){
        var registries=net.minecraft.core.RegistryAccess.fromRegistryOfRegistries(net.minecraft.core.registries.BuiltInRegistries.REGISTRY);
        var chest=TemplateResourcePolicy.freshData(net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState(),registries,null);
        assertEquals("minecraft:chest",chest.getString("id"));assertTrue(chest.getList("Items",10).isEmpty());
        assertFalse(chest.contains("LootTable"));assertFalse(chest.contains("x"));
        var furnace=TemplateResourcePolicy.freshData(net.minecraft.world.level.block.Blocks.FURNACE.defaultBlockState(),registries,null);
        assertEquals("minecraft:furnace",furnace.getString("id"));assertTrue(furnace.getList("Items",10).isEmpty());
        assertNull(TemplateResourcePolicy.freshData(net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK.defaultBlockState(),registries,null));
    }
    @Test void ae2CableTopologyIsPreservedWithoutCopyingPartResources(){
        var authored=new CompoundTag();var part=new CompoundTag();part.putString("id","ae2:interface");
        var inventory=new ListTag();var stack=new CompoundTag();stack.putString("id","minecraft:diamond");inventory.add(stack);part.put("inventory",inventory);
        authored.put("north",part);var cable=new CompoundTag();cable.putString("id","ae2:gray_smart_cable");cable.putLong("energy",10000);authored.put("cable",cable);
        var fresh=new CompoundTag();TemplateResourcePolicy.preserveCableParts(authored,fresh);
        assertEquals("ae2:interface",fresh.getCompound("north").getString("id"));
        assertEquals("ae2:gray_smart_cable",fresh.getCompound("cable").getString("id"));
        assertFalse(fresh.getCompound("north").contains("inventory"));assertFalse(fresh.getCompound("cable").contains("energy"));
        assertTrue(authored.getCompound("north").contains("inventory"));
    }
    @Test void mekanismRoomRoutingSurvivesWithoutCopyingResourcesOrOwner() {
        var source = new CompoundTag();
        var config = new CompoundTag();
        var sides = new int[]{1, 1, 4, 8, 1, 9};
        config.putIntArray("config3", sides);
        config.putIntArray("config4", new int[]{1, 1, 4, 8, 1, Integer.MAX_VALUE});
        config.putBoolean("eject3", true);
        source.put("component_config", config);
        source.putIntArray("connection", new int[]{0, 0, 0, 2, 0, 0});
        source.putBoolean("mode", true);
        source.putInt("dump_left", 1);
        source.putInt("control_type", -1);
        source.put("energy_containers", new ListTag());
        source.put("chemical_tanks", new ListTag());
        source.put("component_frequency", new CompoundTag());
        source.put("component_security", new CompoundTag());
        var restored = new CompoundTag();

        TemplateResourcePolicy.preserveMekanismSettings(source, restored);

        assertArrayEquals(sides, restored.getCompound("component_config").getIntArray("config3"));
        assertTrue(restored.getCompound("component_config").getBoolean("eject3"));
        assertFalse(restored.getCompound("component_config").contains("config4"));
        assertArrayEquals(new int[]{0, 0, 0, 2, 0, 0}, restored.getIntArray("connection"));
        assertTrue(restored.getBoolean("mode"));
        assertEquals(1, restored.getInt("dump_left"));
        for (String key : List.of("energy_containers", "chemical_tanks", "component_frequency", "component_security", "control_type"))
            assertFalse(restored.contains(key));
    }
    private static CompoundTag room(int diamonds){
        var root=new CompoundTag();var size=new ListTag();for(int n:new int[]{16,4,16})size.add(IntTag.valueOf(n));root.put("size",size);
        var palette=new ListTag();var diamond=new CompoundTag();diamond.putString("Name","minecraft:diamond_block");palette.add(diamond);root.put("palette",palette);
        var blocks=new ListTag();for(int x=0;x<diamonds;x++){var b=new CompoundTag();b.putInt("state",0);var pos=new ListTag();pos.add(IntTag.valueOf(x));pos.add(IntTag.valueOf(0));pos.add(IntTag.valueOf(0));b.put("pos",pos);blocks.add(b);}root.put("blocks",blocks);return root;
    }
    @Test void thresholdAllowsExactlyTwoAndRejectsThreeOrZeroAllowed(){
        assertDoesNotThrow(()->TemplateResourcePolicy.validateBlockLimits(room(2),List.of("minecraft:diamond_block=2")));
        assertThrows(IllegalArgumentException.class,()->TemplateResourcePolicy.validateBlockLimits(room(3),List.of("minecraft:diamond_block=2")));
        assertThrows(IllegalArgumentException.class,()->TemplateResourcePolicy.validateBlockLimits(room(1),List.of("minecraft:diamond_block=0")));
    }
    @Test void duplicateCoordinatesAndInvalidPaletteCannotBypassCounting(){
        var root=room(2);root.getList("blocks",10).getCompound(1).put("pos",root.getList("blocks",10).getCompound(0).get("pos").copy());
        assertThrows(IllegalArgumentException.class,()->TemplateResourcePolicy.validateBlockLimits(root,List.of()));
        var invalid=room(1);invalid.getList("blocks",10).getCompound(0).putInt("state",8);
        assertThrows(IllegalArgumentException.class,()->TemplateResourcePolicy.validateBlockLimits(invalid,List.of()));
    }
    @Test void decorativeEntitiesKeepPoseButCannotProvideEquipmentOrIdentity(){
        var entity=new CompoundTag();entity.putString("id","minecraft:armor_stand");entity.putString("UUID","old-id");
        var items=new ListTag();items.add(new CompoundTag());entity.put("ArmorItems",items);entity.put("HandItems",items.copy());
        var pose=new CompoundTag();pose.putInt("Head",1);entity.put("Pose",pose);
        TemplateResourcePolicy.clearEntityResources(entity);
        assertFalse(entity.contains("ArmorItems"));assertFalse(entity.contains("HandItems"));assertFalse(entity.contains("UUID"));
        assertEquals(pose,entity.getCompound("Pose"));
    }
}
