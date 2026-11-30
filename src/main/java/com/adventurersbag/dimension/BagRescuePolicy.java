package com.adventurersbag.dimension;

/** Pure rules for emergency rescue (not a locked-chunk movement boundary). */
final class BagRescuePolicy {
    private static final double MAX_GROUND_DISTANCE = 24.0;

    private BagRescuePolicy() { }

    /** Rescue at the actual minimum build height, not near the room floor. */
    static boolean shouldRescue(double playerY, int minimumBuildY) {
        return Double.isFinite(playerY) && playerY <= minimumBuildY + 1.0D;
    }

    /** Avoid stale last-ground locations when a player flies far from the room. */
    static boolean nearLastGround(double dx, double dz) {
        return Double.isFinite(dx) && Double.isFinite(dz)
                && dx * dx + dz * dz <= MAX_GROUND_DISTANCE * MAX_GROUND_DISTANCE;
    }
}
