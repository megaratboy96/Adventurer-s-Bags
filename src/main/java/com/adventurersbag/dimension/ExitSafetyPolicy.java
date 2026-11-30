package com.adventurersbag.dimension;

/** Pure calculations shared by exit logic and regression tests. */
public final class ExitSafetyPolicy {
    private ExitSafetyPolicy() { }

    /** Preserve original altitude when possible, or clamp to an in-bounds floor. */
    public static int platformFloorY(int minBuildHeight, int maxBuildHeight, int originalFeetY) {
        return Math.max(minBuildHeight + 2, Math.min(originalFeetY - 1, maxBuildHeight - 3));
    }

    /** The support platform is not a portable void-saving ability.
     * Rescue only near its original site, at the real bottom of the dimension. */
    public static boolean shouldRescueFromVoid(double playerY, int minBuildHeight,
                                               double dx, double dz) {
        return playerY <= minBuildHeight + 12
                && dx * dx + dz * dz <= 32.0D * 32.0D;
    }

    /** Rescue while there is still time, but only if the column has no terrain
     * above the world's minimum height. A descent toward real ground is allowed. */
    public static boolean mustRescueOverEmptyVoid(double playerY, int minBuildHeight,
                                                  int platformFloorY, int columnTopY) {
        return columnTopY <= minBuildHeight + 2
                && (playerY < platformFloorY - 12 || playerY < minBuildHeight + 48);
    }

    public static int nextGroundTicks(int previous, boolean safeGround) {
        return safeGround ? Math.min(60, previous + 1) : 0;
    }
}
