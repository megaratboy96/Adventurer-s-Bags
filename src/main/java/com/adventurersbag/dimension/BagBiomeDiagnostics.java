package com.adventurersbag.dimension;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;

import java.util.ArrayList;
import java.util.List;

/**
 * Read-only operator diagnostic: stored quarter-biome versus the biome
 * selected by Minecraft's randomized BiomeManager lookup at block positions.
 * No chunk palettes or blocks are modified.
 */
public final class BagBiomeDiagnostics {
    private BagBiomeDiagnostics() { }

    public static final int[] SAMPLE_OFFSETS = { 1, 5, 9, 13 };

    public record Result(int chunkX, int chunkZ, int y, String[][] stored,
                         String[][] sampled, int mismatches) { }

    public static Result inspect(ServerLevel level, int chunkX, int chunkZ, int y) {
        String[][] direct = new String[4][4];
        String[][] effective = new String[4][4];
        int mismatches = 0;
        for (int zIndex = 0; zIndex < SAMPLE_OFFSETS.length; zIndex++) {
            for (int xIndex = 0; xIndex < SAMPLE_OFFSETS.length; xIndex++) {
                BlockPos position = new BlockPos(chunkX * 16 + SAMPLE_OFFSETS[xIndex], y,
                        chunkZ * 16 + SAMPLE_OFFSETS[zIndex]);
                direct[zIndex][xIndex] = describe(level, level.getBiome(position));
                effective[zIndex][xIndex] = describe(level,
                        level.getBiomeManager().getBiome(position));
                if (!direct[zIndex][xIndex].equals(effective[zIndex][xIndex])) mismatches++;
            }
        }
        return new Result(chunkX, chunkZ, y, direct, effective, mismatches);
    }

    private static String describe(ServerLevel level, Holder<Biome> holder) {
        ResourceLocation key = level.registryAccess().registryOrThrow(Registries.BIOME)
                .getKey(holder.value());
        return key == null ? "unknown" : key.toString();
    }

    public static List<String> summarize(Result result) {
        List<String> lines = new ArrayList<>();
        lines.add("Biome diagnostic at chunk (" + result.chunkX + ", " + result.chunkZ
                + "), Y=" + result.y + "; " + result.mismatches + "/16 sample positions differ.");
        lines.add("Each sample is X/Z offset 1, 5, 9 or 13 within the chunk; rows increase Z.");
        for (int row = 0; row < 4; row++) {
            StringBuilder line = new StringBuilder("Z+").append(SAMPLE_OFFSETS[row]).append(": ");
            for (int column = 0; column < 4; column++) {
                if (column > 0) line.append(" | ");
                line.append(shortName(result.stored[row][column]));
                if (!result.stored[row][column].equals(result.sampled[row][column])) {
                    line.append(" -> ").append(shortName(result.sampled[row][column]));
                }
            }
            lines.add(line.toString());
        }
        lines.add("Format: stored -> sampled (arrows appear only where different). This command is read-only.");
        return lines;
    }

    private static String shortName(String id) {
        return id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
    }
}
