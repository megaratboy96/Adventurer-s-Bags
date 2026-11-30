package com.adventurersbag.dimension;

import com.adventurersbag.AdventurersBagMod;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.List;

/**
 * Phase 6n: Assign climate only to newly built author-designed rooms.
 * No fluid ticking hooks, worldgen mixins, or changes to neighboring chunks.
 * The normal Minecraft chunk serializer persists its biome palettes.
 */
public final class BagRoomBiome {
    private BagRoomBiome() { }

    /** Explicit structure ids, not room labels, keep the mapping deterministic. */
    public static ResourceKey<Biome> biomeFor(ResourceLocation templateId) {
        if (templateId == null || !"adventurersbag".equals(templateId.getNamespace())) return null;
        return switch (templateId.getPath()) {
            case "rooms/full/ice_room" -> Biomes.SNOWY_PLAINS;
            // Desert and badlands share the highest vanilla Overworld base temperature.
            case "rooms/full/forge" -> Biomes.DESERT;
            default -> null;
        };
    }

    /** User-facing climate setting: 0=template default, 1=plains, 2=desert, 3=snowy plains, 4=warm ocean. */
    public static ResourceKey<Biome> climate(int setting, ResourceLocation templateId) {
        return switch (setting) {
            case 1 -> Biomes.PLAINS;
            case 2 -> Biomes.DESERT;
            case 3 -> Biomes.SNOWY_PLAINS;
            case 4 -> Biomes.WARM_OCEAN;
            default -> biomeFor(templateId);
        };
    }

    /** Must be invoked on the server thread after a successful, one-time room unlock. */
    public static void applyForTemplate(ServerLevel level, int chunkX, int chunkZ,
                                        ResourceLocation templateId) {
        applyClimate(level, chunkX, chunkZ, 0, templateId);
    }

    /** Changes one bag chunk only. Safe for an existing room; never touches neighbors. */
    public static void applyClimate(ServerLevel level, int chunkX, int chunkZ,
                                    int setting, ResourceLocation templateId) {
        ResourceKey<Biome> target = climate(setting, templateId);
        if (target != null) applyBiome(level, chunkX, chunkZ, target.location());
    }

    public static void applyBiome(ServerLevel level, int chunkX, int chunkZ, ResourceLocation id) {
        if (id == null) return;
        var target = ResourceKey.create(Registries.BIOME, id);

        Holder<Biome> biome = level.registryAccess()
                .registryOrThrow(Registries.BIOME).getHolder(target).orElse(null);
        if (biome == null) return;
        LevelChunk chunk = level.getChunk(chunkX, chunkZ);
        LevelChunkSection[] sections = chunk.getSections();

        // Each chunk section has a 4x4x4 biome palette. Filling only this
        // chunk's sections also covers basements and tall player modifications.
        // This resolver is constant and does not require a climate sampler.
        for (int index = 0; index < sections.length; index++) {
            int sectionY = chunk.getSectionYFromSectionIndex(index);
            sections[index].fillBiomesFromNoise(
                    (quartX, quartY, quartZ, sampler) -> biome,
                    null, chunkX * 4, sectionY * 4, chunkZ * 4);
        }
        chunk.setUnsaved(true);

        // Clients already watching the chunk need its updated biome palette.
        // A packet is sent only once when the room is first built.
        var packet = ClientboundChunksBiomesPacket.forChunks(List.of(chunk));
        for (ServerPlayer player : level.players()) {
            player.connection.send(packet);
        }
        AdventurersBagMod.LOGGER.debug("Set biome {} in bag room chunk ({},{}) in {}",
                target.location(), chunkX, chunkZ, level.dimension().location());
    }
}
