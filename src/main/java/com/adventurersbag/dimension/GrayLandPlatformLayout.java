package com.adventurersbag.dimension;

/** Server-independent footprint: 3x3 support, outer ring with a southern exit. */
public final class GrayLandPlatformLayout {
    private GrayLandPlatformLayout() { }
    public static boolean floor(int dx, int dz) {
        return Math.abs(dx) <= 1 && Math.abs(dz) <= 1;
    }
    public static boolean wall(int dx, int dz) {
        return Math.abs(dx) <= 2 && Math.abs(dz) <= 2
                && !floor(dx, dz) && !(dx == 0 && dz == 2);
    }
}
