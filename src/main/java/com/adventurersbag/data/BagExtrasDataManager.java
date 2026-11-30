package com.adventurersbag.data;

import com.adventurersbag.AdventurersBagMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Fail-closed loader: never overwrite a malformed Lost & Found file with empty storage. */
public final class BagExtrasDataManager {
    private static BagExtrasData instance;
    private BagExtrasDataManager() { }
    public static BagExtrasData getIfInitialized() { return instance; }
    public static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(ServerStartingEvent.class,BagExtrasDataManager::start);
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class,event -> instance=null);
    }
    public static BagExtrasData get() {
        if (instance == null) throw new IllegalStateException("Bag extra data is not initialized");
        return instance;
    }
    private static void start(ServerStartingEvent event) {
        MinecraftServer server=event.getServer();
        var storage=server.overworld().getDataStorage();
        Path path=server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(BagExtrasData.STORAGE_ID+".dat");
        BagExtrasData loaded;
        if (Files.exists(path)) {
            try {
                CompoundTag root=storage.readTagFromDisk(BagExtrasData.STORAGE_ID,(DataFixTypes)null,0);
                if (!root.contains("data", Tag.TAG_COMPOUND)) throw new IllegalArgumentException("Missing extra-data payload");
                loaded=BagExtrasData.load(root.getCompound("data"),server.overworld().registryAccess());
            } catch (IOException | RuntimeException ex) {
                throw new IllegalStateException("Cannot load Lost & Found and bag names from " + path
                        + ". Preserving the file and aborting server startup to prevent data loss.",ex);
            }
        } else if (Files.notExists(path)) {
            loaded=new BagExtrasData();
            loaded.setDirty();
        } else throw new IllegalStateException("Cannot determine state of " + path);
        storage.set(BagExtrasData.STORAGE_ID,loaded);
        instance=loaded;
        AdventurersBagMod.LOGGER.info("Loaded per-bag Lost & Found and names data");
    }
}
