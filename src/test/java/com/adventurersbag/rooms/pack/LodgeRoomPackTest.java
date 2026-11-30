package com.adventurersbag.rooms.pack;

import com.adventurersbag.dimension.StarterRoomPreview;
import com.adventurersbag.rooms.TemplateResourcePolicy;
import com.google.gson.JsonParser;
import java.io.*;
import java.util.*;
import java.util.zip.ZipInputStream;
import net.minecraft.SharedConstants;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class LodgeRoomPackTest {
    @BeforeAll static void bootstrap(){SharedConstants.tryDetectVersion();Bootstrap.bootStrap();}
    private static Map<String,CompoundTag> structures() throws Exception {
        return structures("adventurers-lodge.zip");
    }
    private static Map<String,CompoundTag> structures(String archive) throws Exception {
        var result=new HashMap<String,CompoundTag>();
        try(var resource=LodgeRoomPackTest.class.getResourceAsStream("/room-packs/" + archive)){
            assertNotNull(resource);
            try(var zip=new ZipInputStream(resource)){
                java.util.zip.ZipEntry entry;
                while((entry=zip.getNextEntry())!=null)if(entry.getName().endsWith(".nbt"))
                    result.put(entry.getName().substring(entry.getName().lastIndexOf('/')+1).replace(".nbt",""),NbtIo.readCompressed(new ByteArrayInputStream(zip.readAllBytes()),NbtAccounter.create(8*1024*1024)));
            }
        }
        return result;
    }
    private static Map<BlockPos,BlockState> blocks(CompoundTag root){
        var result=new HashMap<BlockPos,BlockState>();var palette=root.getList("palette",10);
        for(var value:root.getList("blocks",10)){
            var entry=(CompoundTag)value;var pos=entry.getList("pos",3);
            result.put(new BlockPos(pos.getInt(0),pos.getInt(1),pos.getInt(2)),NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),palette.getCompound(entry.getInt("state"))));
        }
        return result;
    }
    @Test void allFourRoomsHaveValidVanillaStatesAndCorrectFootprints() throws Exception {
        var rooms=structures();assertEquals(Set.of("bedroom","treasure","workshop","base"),rooms.keySet());
        assertValidStates(rooms);
    }
    @Test void expansionRoomsMatchTheOriginalFootprintAndEntrances() throws Exception {
        var rooms = structures("adventurers-lodge-expansion.zip");
        assertEquals(Set.of("archive", "kitchen", "conservatory", "cartography"), rooms.keySet());
        assertValidStates(rooms);
        assertOpenEntrances(rooms);
    }
    @Test void utilityRoomsFitTheLodgeAndHaveWorkingVanillaFixtures() throws Exception {
        var rooms = structures("adventurers-lodge-utility.zip");
        var oreworks = rooms.remove("oreworks");
        assertNotNull(oreworks);
        TemplateResourcePolicy.validateBlockLimits(oreworks, List.of());
        assertEquals(Set.of("cold_pantry", "library", "farm"), rooms.keySet());
        assertValidStates(rooms);
        assertOpenEntrances(rooms, Set.of("farm"));

        var library = blocks(rooms.get("library"));
        var table = new BlockPos(3, 1, 3);
        assertTrue(library.get(table).is(Blocks.ENCHANTING_TABLE));
        long activeShelves = EnchantingTableBlock.BOOKSHELF_OFFSETS.stream().filter(offset -> {
            var shelf = library.get(table.offset(offset));
            var gap = library.get(table.offset(offset.getX() / 2, offset.getY(), offset.getZ() / 2));
            return shelf.is(Blocks.BOOKSHELF) && gap.isAir();
        }).count();
        assertEquals(15, activeShelves);

        var farm = blocks(rooms.get("farm"));
        for (var crop : List.of(Blocks.WHEAT, Blocks.CARROTS, Blocks.POTATOES, Blocks.BEETROOTS)) {
            var plants = farm.entrySet().stream().filter(entry -> entry.getValue().is(crop)).toList();
            assertEquals(15, plants.size());
            for (var plant : plants) {
                var soil = plant.getKey().below();
                var state = farm.get(soil);
                assertTrue(state.is(Blocks.FARMLAND));
                assertEquals(7, state.getValue(FarmBlock.MOISTURE));
                assertTrue(farm.entrySet().stream().anyMatch(entry -> entry.getValue().is(Blocks.WATER)
                        && entry.getKey().getY() == soil.getY()
                        && Math.abs(entry.getKey().getX() - soil.getX()) <= 4
                        && Math.abs(entry.getKey().getZ() - soil.getZ()) <= 4));
            }
        }
    }
    private static void assertValidStates(Map<String, CompoundTag> rooms) {
        for(var room:rooms.values()){
            TemplateResourcePolicy.validateBlockLimits(room,List.of());assertNull(StarterRoomPreview.missingBlock(room));
            var size=room.getList("size",3);assertEquals(16,size.getInt(0));assertEquals(8,size.getInt(1));assertEquals(16,size.getInt(2));
            assertEquals(2048,room.getList("blocks",10).size());
            for(var tag:room.getList("palette",10)){
                var state=(CompoundTag)tag;String id=state.getString("Name");assertTrue(id.startsWith("minecraft:"));
                var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));var properties=state.getCompound("Properties");
                for(String key:properties.getAllKeys()){
                    var property=block.getStateDefinition().getProperty(key);assertNotNull(property,id+" / "+key);
                    assertTrue(property.getValue(properties.getString(key)).isPresent(),id+" / "+key+"="+properties.getString(key));
                }
            }
        }
    }
    @Test void everyRoomHasFourOpenEntrancesClearCenterAndCompleteRoof() throws Exception {
        assertOpenEntrances(structures());
    }
    private static void assertOpenEntrances(Map<String, CompoundTag> rooms) {
        assertOpenEntrances(rooms, Set.of());
    }
    private static void assertOpenEntrances(Map<String, CompoundTag> rooms, Set<String> roomsWithPlanters) {
        for(var entry:rooms.entrySet()){
            var room = entry.getValue();
            int details=StarterRoomPreview.inspect(room,0);assertNotNull(StarterRoomPreview.arrival(details));assertEquals("N E S W",StarterRoomPreview.entrances(details));
            var blocks=blocks(room);
            for(int x=0;x<16;x++)for(int z=0;z<16;z++){
                boolean aisle = x >= 6 && x <= 9 || z >= 6 && z <= 9;
                if (aisle || !roomsWithPlanters.contains(entry.getKey()))
                    assertTrue(blocks.get(new BlockPos(x,0,z)).isFaceSturdy(EmptyBlockGetter.INSTANCE,BlockPos.ZERO,Direction.UP));
                assertFalse(blocks.get(new BlockPos(x,7,z)).isAir());
                if((x>=6&&x<=9||z>=6&&z<=9)&&x>0&&x<15&&z>0&&z<15)
                    for(int y=1;y<=2;y++)assertTrue(blocks.get(new BlockPos(x,y,z)).isAir(),new BlockPos(x,y,z).toShortString());
            }
        }
    }
    @Test void bedsArePairedAndAllDoubleChestsRemainUsable() throws Exception {
        int beds=0,chests=0;
        for(var room:structures().values()){
            var blocks=blocks(room);
            for(var e:blocks.entrySet()){
                var state=e.getValue();var pos=e.getKey();
                if(state.getBlock() instanceof BedBlock&&state.getValue(BedBlock.PART)==BedPart.FOOT){
                    var head=blocks.get(pos.relative(state.getValue(BedBlock.FACING)));
                    assertNotNull(head);assertTrue(head.is(state.getBlock()));assertEquals(BedPart.HEAD,head.getValue(BedBlock.PART));beds++;
                }
                if(state.is(Blocks.CHEST)){
                    assertFalse(blocks.get(pos.above()).isRedstoneConductor(EmptyBlockGetter.INSTANCE,pos.above()),"Chest lid blocked at "+pos);
                    if(state.getValue(ChestBlock.TYPE)!=ChestType.SINGLE){
                        var partner=blocks.get(pos.relative(ChestBlock.getConnectedDirection(state)));
                        assertNotNull(partner);assertTrue(partner.is(Blocks.CHEST));assertNotEquals(state.getValue(ChestBlock.TYPE),partner.getValue(ChestBlock.TYPE));
                    }
                    chests++;
                }
            }
        }
        assertEquals(2,beds);assertTrue(chests>=12);
    }
    @Test void treasuryHasEmptyStandsAndHearthsAreEnclosedWithoutLava() throws Exception {
        var rooms=structures();assertTrue(StarterRoomPreview.hasChest(StarterRoomPreview.inspect(rooms.get("treasure"),0)));
        var stands=rooms.get("treasure").getList("entities",10);assertEquals(2,stands.size());
        for(var value:stands){var nbt=((CompoundTag)value).getCompound("nbt");assertEquals("minecraft:armor_stand",nbt.getString("id"));assertFalse(nbt.contains("UUID"));assertFalse(nbt.contains("ArmorItems"));assertFalse(nbt.contains("HandItems"));}
        for(var room:rooms.values()){
            var blocks=blocks(room);
            for(var e:blocks.entrySet()){
                assertFalse(e.getValue().is(Blocks.LAVA));assertFalse(e.getValue().is(Blocks.FIRE));
                if(e.getValue().is(Blocks.CAMPFIRE)){
                    assertTrue(blocks.get(e.getKey().south()).is(Blocks.IRON_BARS));
                    assertTrue(blocks.get(e.getKey().south().above()).is(Blocks.IRON_BARS));
                    assertTrue(blocks.get(e.getKey().east()).is(Blocks.STONE_BRICKS));assertTrue(blocks.get(e.getKey().west()).is(Blocks.STONE_BRICKS));
                }
            }
        }
    }
}
