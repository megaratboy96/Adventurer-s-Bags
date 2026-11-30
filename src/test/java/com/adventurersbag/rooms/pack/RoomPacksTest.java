package com.adventurersbag.rooms.pack;

import com.adventurersbag.menu.*;
import com.google.gson.JsonParser;
import java.util.*;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class RoomPacksTest {
    @Test void fourthStarterRoomIsIncludedEvenForPremiumExpansionRooms() {
        String oreworks = "adventurers_lodge_utility:oreworks";
        assertFalse(RoomPacks.starterUsesCatalogPrice(oreworks, 3));
        assertFalse(RoomPacks.starterUsesCatalogPrice("adventurers_lodge_utility:farm", 3));
        assertFalse(RoomPacks.starterUsesCatalogPrice("base", 3));
        assertTrue(RoomPacks.starterUsesCatalogPrice("ae2", 1));
        assertFalse(RoomPacks.starterUsesCatalogPrice("treasure", 1));
    }
    @Test void builtInAndCustomRoomsHaveDefinedExpansionDefaults() {
        assertEquals("5 Emeralds", BagShopPrices.room("base").label());
        assertEquals(1, BagShopPrices.room("ae2").count());
        assertEquals(1, BagShopPrices.room("mekanism_ore_processing").count());
        assertEquals(10, BagShopPrices.room("custom").count());
        assertTrue(BagRoomCatalog.ENTRIES.subList(0, BagRoomCatalog.BUILTIN_COUNT).stream()
                .allMatch(entry -> BagShopPrices.room(entry.templateName()).count() > 0));
    }
    @BeforeAll static void bootstrap(){SharedConstants.tryDetectVersion();Bootstrap.bootStrap();}
    @AfterEach void reset(){RoomPacks.install(List.of(),true,List.of());}
    private static RoomDefinition room(String id,String role){
        return RoomDefinition.parse(ResourceLocation.parse(id),JsonParser.parseString("""
                {"name":"Village Workshop","structure":"village:rooms/workshop","icon":"minecraft:anvil",
                 "price":{"item":"minecraft:gold_ingot","count":20},"role":"%s","starter":true,
                 "floor_layer":1,"description":"An authored room"}
                """.formatted(role)).getAsJsonObject());
    }
    @Test void definitionsRoundTripAndCarryCustomCurrencyAndFloor(){
        var d=room("village:workshop","workshop");
        assertEquals(d,RoomDefinition.parse(d.id(),d.json()));assertEquals(20,d.priceCount());assertEquals(1,d.floorLayer());
        RoomPacks.install(List.of(d),false,List.of());
        assertTrue(BagRoomCatalog.filter("Workshop","All").stream().allMatch(e->e.templateName().equals("village:workshop")));
        var entry=BagRoomCatalog.byTemplate("village:workshop");assertEquals(Items.ANVIL,entry.icon());
        assertEquals("workshop",RoomPacks.role(entry.templateName()));
        var selection=BagRoomCatalog.chooseTemplate(entry.id(),net.minecraft.util.RandomSource.create());
        assertEquals(63,selection.bottomY());assertEquals(d.structure(),selection.structure());
        assertEquals(d.priceItem(),BagShopPrices.room(d.id().toString()).itemId());
        assertEquals(20,BagShopPrices.room(d.id().toString()).count());
    }
    @Test void hiddenEntriesStayResolvableButCannotBePurchased(){
        var d=room("village:workshop","workshop");RoomPacks.install(List.of(d),true,List.of("village:workshop","adventurersbag:pool"));
        var entry=BagRoomCatalog.byTemplate(d.id().toString());assertNotNull(entry);assertFalse(entry.available());
        assertNull(BagRoomCatalog.chooseTemplate(entry.id(),net.minecraft.util.RandomSource.create()));assertFalse(BagRoomCatalog.get(8).available());
    }
    @Test void reloadReplacesOnlyCatalogEntriesAndKeepsBuiltinIds(){
        RoomPacks.install(List.of(room("village:workshop","workshop")),true,List.of());
        int revision=RoomPacks.revision();RoomPacks.install(RoomPacks.all(),true,List.of());assertEquals(revision,RoomPacks.revision());
        assertEquals(13,BagRoomCatalog.ENTRIES.size());RoomPacks.install(List.of(),true,List.of());
        assertEquals(12,BagRoomCatalog.ENTRIES.size());assertEquals("bedroom",BagRoomCatalog.get(2).templateName());
    }
    @Test void malformedMetadataAndInvalidPriceOverridesAreRejected(){
        var d=room("village:workshop","workshop");var j=d.json();j.addProperty("role","anything");
        assertThrows(IllegalArgumentException.class,()->RoomDefinition.parse(d.id(),j));
        assertNotNull(RoomPackConfig.parsePriceOverride("village:workshop=minecraft:emerald,0"));
        assertNull(RoomPackConfig.parsePriceOverride("village:workshop=minecraft:emerald,65"));
        assertNull(RoomPackConfig.parsePriceOverride("village:workshop=minecraft:emerald,-1"));
        assertNull(RoomPackConfig.parsePriceOverride("broken"));
        var decimal=d.json();decimal.getAsJsonObject("price").addProperty("count",1.5);
        assertThrows(ArithmeticException.class,()->RoomDefinition.parse(d.id(),decimal));
    }
    @Test void catalogPacketRoundTripPreservesCurrencyVisibilityAndMetadata(){
        var d=room("village:workshop","workshop");
        var packet=new RoomPackPackets.Catalog(List.of(d),false,List.of(d.id().toString()));
        var buffer=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),net.minecraft.core.RegistryAccess.fromRegistryOfRegistries(net.minecraft.core.registries.BuiltInRegistries.REGISTRY));
        try{RoomPackPackets.Catalog.CODEC.encode(buffer,packet);assertEquals(packet,RoomPackPackets.Catalog.CODEC.decode(buffer));assertEquals(0,buffer.readableBytes());}
        finally{buffer.release();}
    }
    @Test void packStarterRolesFollowSetupOrder(){
        var bedroom=room("village:bedroom","bedroom");var treasure=room("village:treasure","treasure");var workshop=room("village:workshop","workshop");
        RoomPacks.install(List.of(bedroom,treasure,workshop),false,List.of());
        assertTrue(RoomPacks.starterAllowed(bedroom.id().toString(),0));assertFalse(RoomPacks.starterAllowed(workshop.id().toString(),0));
        assertTrue(RoomPacks.starterAllowed(treasure.id().toString(),1));assertTrue(RoomPacks.starterAllowed(workshop.id().toString(),2));
        assertTrue(RoomPacks.starterAllowed(treasure.id().toString(),3));assertFalse(RoomPacks.starterAllowed(bedroom.id().toString(),3));
    }
    @Test void suppliedExamplePackContainsFourValidRoomStructures(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var roles=new HashSet<String>();
        var archive=directory.resolve("village-rooms.zip");
        try(var resource=getClass().getResourceAsStream("/room-packs/village-rooms.zip")){
            assertNotNull(resource);java.nio.file.Files.copy(resource,archive);
        }
        try(var zip=new java.util.zip.ZipFile(archive.toFile())){
            assertNotNull(zip.getEntry("pack.mcmeta"));
            for(var entry:zip.stream().filter(e->e.getName().endsWith(".json")).toList()){
                var id=ResourceLocation.parse("village_rooms:"+java.nio.file.Path.of(entry.getName()).getFileName().toString().replace(".json",""));
                RoomDefinition d;try(var reader=new java.io.InputStreamReader(zip.getInputStream(entry),java.nio.charset.StandardCharsets.UTF_8)){d=RoomDefinition.parse(id,JsonParser.parseReader(reader).getAsJsonObject());}
                var structure=zip.getEntry("data/"+d.structure().getNamespace()+"/structure/"+d.structure().getPath()+".nbt");assertNotNull(structure);
                try(var input=zip.getInputStream(structure)){
                    var nbt=net.minecraft.nbt.NbtIo.readCompressed(input,net.minecraft.nbt.NbtAccounter.create(8*1024*1024));
                    com.adventurersbag.rooms.TemplateResourcePolicy.validateBlockLimits(nbt,List.of());
                    var size=nbt.getList("size",3);assertEquals(16,size.getInt(0));assertEquals(16,size.getInt(2));assertTrue(d.floorLayer()<size.getInt(1));
                }
                assertTrue(d.starter());roles.add(d.role());
            }
        }
        assertEquals(Set.of("bedroom","treasure","workshop","ordinary"),roles);
    }
    @Test void ae2RoleAlwaysRequiresAe2(){assertTrue(room("village:me","ae2").requiredMods().contains("ae2"));}
}
