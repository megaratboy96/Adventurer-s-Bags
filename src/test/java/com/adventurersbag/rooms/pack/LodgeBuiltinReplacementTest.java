package com.adventurersbag.rooms.pack;

import com.adventurersbag.dimension.BagFullRoomTemplates;
import com.adventurersbag.dimension.StarterRoomPreview;
import com.adventurersbag.rooms.TemplateResourcePolicy;
import java.io.*;
import java.util.*;
import java.util.zip.ZipInputStream;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.*;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class LodgeBuiltinReplacementTest {
    @BeforeAll static void bootstrap(){SharedConstants.tryDetectVersion();Bootstrap.bootStrap();}
    @Test void overridePackReplacesEveryBuiltinVariantAtItsCorrectFloorHeight() throws Exception {
        var files=new HashSet<String>();
        try(var resource=getClass().getResourceAsStream("/room-packs/adventurers-lodge-builtin-replacement.zip")){
            assertNotNull(resource);
            try(var zip=new ZipInputStream(resource)){
                java.util.zip.ZipEntry entry;
                while((entry=zip.getNextEntry())!=null){
                    String path=entry.getName();assertFalse(path.endsWith(".json"),"Replacement must not add catalog entries");
                    if(!path.endsWith(".nbt"))continue;
                    files.add(path);
                    var nbt=NbtIo.readCompressed(new ByteArrayInputStream(zip.readAllBytes()),NbtAccounter.create(8*1024*1024));
                    TemplateResourcePolicy.validateBlockLimits(nbt,List.of());assertNull(StarterRoomPreview.missingBlock(nbt));
                    int floor=path.endsWith("/workshop.nbt")?1:0;
                    int details=StarterRoomPreview.inspect(nbt,floor);
                    assertNotNull(StarterRoomPreview.arrival(details));assertEquals("N E S W",StarterRoomPreview.entrances(details));
                    assertEquals(floor==1?9:8,nbt.getList("size",3).getInt(1));
                }
            }
        }
        String prefix="data/adventurersbag/structure/rooms/full/";
        assertEquals(18,files.size());
        assertTrue(files.contains(prefix+"bedroom.nbt"));assertTrue(files.contains(prefix+"treasure_room.nbt"));assertTrue(files.contains(prefix+"workshop.nbt"));
        for(String color:BagFullRoomTemplates.BASE_COLORS)assertTrue(files.contains(prefix+"base/"+color+".nbt"));
    }
}
