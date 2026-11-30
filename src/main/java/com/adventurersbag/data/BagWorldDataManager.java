package com.adventurersbag.data;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Manages the global Adventurer's Bags database during server lifecycle.
 *
 * The database is stored in the Overworld's SavedData storage.
 * Existing files are validated before registration to prevent accidental
 * replacement of corrupted data.
 */
public final class BagWorldDataManager {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static BagWorldData instance;

    private BagWorldDataManager() {
    }

    /**
     * Registers the server lifecycle event handlers.
     */
    public static void registerEvents() {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                ServerStartingEvent.class,
                BagWorldDataManager::onServerStarting
        );

        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                ServerStoppedEvent.class,
                BagWorldDataManager::onServerStopped
        );
    }

    /**
     * Returns the currently loaded world database.
     *
     * @throws IllegalStateException if the server database has not been loaded
     */
    public static BagWorldData get() {
        if (instance == null) {
            throw new IllegalStateException(
                    "Adventurer's Bags world data has not been initialized."
            );
        }

        return instance;
    }

    /**
     * Non-throwing lookup for listeners that may run before ServerStartingEvent.
     * Such listeners must never force data loading during world creation.
     */
    public static BagWorldData getIfInitialized() {
        return instance;
    }

    private static void onServerStarting(ServerStartingEvent event) {
        load(event.getServer());
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        instance = null;
        LOGGER.info("Adventurer's Bags world data reference cleared.");
    }

    /**
     * Loads and validates the database from the Overworld.
     */
    private static void load(MinecraftServer server) {
        Objects.requireNonNull(server, "server");

        DimensionDataStorage storage =
                server.overworld().getDataStorage();

        Path databasePath = server.getWorldPath(LevelResource.ROOT)
                .resolve("data")
                .resolve(BagWorldData.STORAGE_ID + ".dat");

        BagWorldData loadedData;

        if (Files.exists(databasePath)) {
            LOGGER.info(
                    "Loading Adventurer's Bags world database from {}",
                    databasePath
            );

            try {
                // This is our custom database format, not vanilla world data.
                // Pass null to skip Minecraft's vanilla data-fixing system.
                CompoundTag root = storage.readTagFromDisk(
                        BagWorldData.STORAGE_ID,
                        (DataFixTypes) null,
                        0
                );

                if (!root.contains("data", Tag.TAG_COMPOUND)) {
                    throw new IllegalStateException(
                            "Database file does not contain a valid data compound."
                    );
                }

                loadedData = BagWorldData.load(
                        root.getCompound("data"),
                        server.overworld().registryAccess()
                );

            } catch (IOException | RuntimeException exception) {
                throw new IllegalStateException(
                        "Failed to load Adventurer's Bags database at "
                                + databasePath
                                + ". The existing file has been preserved. "
                                + "Server startup is being aborted to prevent data loss.",
                        exception
                );
            }

            LOGGER.info(
                    "Loaded {} Adventurer's Bags records.",
                    loadedData.getRecords().size()
            );

        } else if (Files.notExists(databasePath)) {
            LOGGER.info(
                    "No Adventurer's Bags database found. Creating a new database."
            );

            loadedData = new BagWorldData();
            loadedData.setDirty();

        } else {
            throw new IllegalStateException(
                    "Cannot determine whether the Adventurer's Bags database "
                            + "exists at " + databasePath
                            + ". Refusing to create a replacement."
            );
        }

        storage.set(BagWorldData.STORAGE_ID, loadedData);
        instance = loadedData;

        LOGGER.info("Adventurer's Bags world database initialized.");
    }
}
