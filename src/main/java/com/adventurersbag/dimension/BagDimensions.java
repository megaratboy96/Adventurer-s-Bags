package com.adventurersbag.dimension;

import com.adventurersbag.AdventurersBagMod;
import com.adventurersbag.data.BagRecord;
import com.adventurersbag.data.BagWorldDataManager;
import dev.galacticraft.dynamicdimensions.api.DynamicDimensionRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.biome.Biomes;
import java.util.Optional;
import java.util.List;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.valueproviders.UniformInt;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.OptionalLong;
import java.util.UUID;

/**
 * Stage 5a: stable UUID-to-dimension identity and non-destructive loading.
 * Bag dimensions generate as void terrain. The four-chunk prototype
 * starter interior is placed once on first entry, not during dimension reload.
 */
public final class BagDimensions {
    private BagDimensions() { }

    public static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(BagDimensions::onServerStarted);
    }

    public static ResourceLocation idFor(UUID bagId) {
        return ResourceLocation.fromNamespaceAndPath(
                AdventurersBagMod.MOD_ID, "bag_" + bagId.toString().replace('-', '_'));
    }

    private static FlatLevelSource generator(MinecraftServer server) {
        var access = server.registryAccess();
        // Empty flat layers produce true void terrain. No stone, bedrock,
        // grass or structures are generated outside the starter rooms.
        var voidBiome = access.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.THE_VOID);
        FlatLevelGeneratorSettings settings = new FlatLevelGeneratorSettings(
                Optional.empty(), voidBiome, List.of());
        settings.updateLayers();
        return new FlatLevelSource(settings);
    }

    private static DimensionType type() {
        return new DimensionType(OptionalLong.empty(), true, false, false, true,
                1.0D, true, false, -64, 384, 384,
                BlockTags.INFINIBURN_OVERWORLD,
                BuiltinDimensionTypes.OVERWORLD_EFFECTS, 0.0F,
                new DimensionType.MonsterSettings(false, true, UniformInt.of(0, 7), 0));
    }

    /**
     * Loads previously assigned dimensions when the server is ready.
     * Failure deliberately halts startup rather than silently replacing a world.
     */
    private static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        for (BagRecord record : BagWorldDataManager.get().getRecords().values()) {
            if (record.getDimensionId() != null && !ensureLoaded(server, record.getDimensionId())) {
                throw new IllegalStateException("Could not restore pocket dimension "
                        + record.getDimensionId() + " for bag " + record.getBagId()
                        + ". Check logs and backups; no data was deliberately deleted.");
            }
        }
    }

    public static boolean ensureLoaded(MinecraftServer server, ResourceLocation id) {
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
        if (server.getLevel(key) != null) return true;
        DynamicDimensionRegistry registry = DynamicDimensionRegistry.from(server);
        // A preexisting dimension we do not own must not be overwritten or hijacked.
        if (registry.dynamicDimensionExists(key)) return true; // may be pending insertion next tick
        if (registry.anyDimensionExists(id)) return false;
        return load(server, registry, id) != null;
    }

    private static ServerLevel load(MinecraftServer server, DynamicDimensionRegistry registry, ResourceLocation id) {
        try {
            return registry.loadDynamicDimension(id, generator(server), type());
        } catch (RuntimeException exception) {
            AdventurersBagMod.LOGGER.error("Failed to load pocket dimension {}", id, exception);
            return null;
        }
    }

    /**
     * Creates a new dimension only for an unassigned bag. Never changes an
     * existing bag's permanent dimension identity.
     */
    public static boolean assignNew(MinecraftServer server, UUID bagId) {
        return assignNew(server, bagId, level -> {});
    }

    public static boolean assignNew(MinecraftServer server, UUID bagId,
                                    java.util.function.Consumer<ServerLevel> initialize) {
        var database = BagWorldDataManager.get();
        BagRecord record = database.getRecord(bagId);
        if (record == null || record.getDimensionId() != null) return false;
        ResourceLocation id = idFor(bagId);
        if (database.getRecordByDimension(id) != null) return false;
        DynamicDimensionRegistry registry = DynamicDimensionRegistry.from(server);
        if (!registry.canCreateDimension(id)) return false;
        // Use the returned level while it is waiting to be inserted in the server's level map.
        ServerLevel level = load(server, registry, id);
        if (level == null) {
            AdventurersBagMod.LOGGER.error("Dynamic Dimensions did not return a level for bag {} ({})", bagId, id);
            return false;
        }
        if (!database.assignDimension(bagId, id)) {
            AdventurersBagMod.LOGGER.error("Dimension {} loaded but could not be assigned to bag {}; do not reuse this ID", id, bagId);
            return false;
        }
        initialize.accept(level);
        return true;
    }
}
