package com.adventurersbag.treasure;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;

/** Coordinates shared by the remote landing picker and server validation. */
public final class StructureMovePlacement {
    private StructureMovePlacement() {}

    public static int maximumSize(boolean upgraded) { return upgraded ? 8 : 5; }

    public static boolean allowedSize(int size, boolean upgraded) {
        return size >= 3 && size <= maximumSize(upgraded);
    }

    public static boolean insideRoom(BlockPos anchor, int chunkX, int chunkZ, int size, int minY, int maxY) {
        int x = anchor.getX() - chunkX * 16, z = anchor.getZ() - chunkZ * 16;
        return (size >= 3 && size <= 8) && x >= 0 && z >= 0 && x + size <= 16 && z + size <= 16
                && anchor.getY() > minY && anchor.getY() + size <= maxY;
    }

    /** Prefer a centered footprint, then the closest legal one still containing the clicked tile. */
    public static int anchorForCell(int cell, int size, java.util.BitSet validAnchors) {
        if (cell < 0 || cell >= 256 || (size < 3 || size > 8)) return -1;
        int x = cell % 16, z = cell / 16;
        int desiredX = Math.clamp(x - size / 2, 0, 16 - size);
        int desiredZ = Math.clamp(z - size / 2, 0, 16 - size);
        int desired = desiredZ * 16 + desiredX;
        if (validAnchors.get(desired)) return desired;
        int best = -1, distance = Integer.MAX_VALUE;
        for (int candidate = validAnchors.nextSetBit(0); candidate >= 0 && candidate < 256;
             candidate = validAnchors.nextSetBit(candidate + 1)) {
            int cx = candidate % 16, cz = candidate / 16;
            if (cx + size > 16 || cz + size > 16 || x < cx || x >= cx + size || z < cz || z >= cz + size) continue;
            int dx = 2 * cx + size - (2 * x + 1), dz = 2 * cz + size - (2 * z + 1);
            int score = dx * dx + dz * dz;
            if (score < distance) { best = candidate; distance = score; }
        }
        // Keep a blocked preview local; never jump to unrelated free space.
        return best >= 0 ? best : desired;
    }

    static List<Integer> nearestFloors(Collection<Integer> heights, int preferredY) {
        return heights.stream().distinct().sorted(Comparator.comparingLong((Integer y) -> Math.abs((long) y - preferredY))
                .thenComparing(Comparator.reverseOrder())).toList();
    }
}
