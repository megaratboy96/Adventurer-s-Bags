package com.adventurersbag.menu;

/** Pure mapping rules shared by planner menu and its unit tests. */
public final class BagExpansionPlannerLayout {
    public static final int SIDE = 11;
    public static final int CELLS = SIDE * SIDE;
    public static final int MAX_PAN = 64;

    private BagExpansionPlannerLayout() { }

    public static int chunkX(int index, int centerX) {
        checkIndex(index);
        return centerX + index % SIDE - SIDE / 2;
    }

    public static int chunkZ(int index, int centerZ) {
        checkIndex(index);
        return centerZ + index / SIDE - SIDE / 2;
    }

    public static int pan(int current, int step) {
        return Math.max(-MAX_PAN, Math.min(MAX_PAN, current + step));
    }

    private static void checkIndex(int index) {
        if (index < 0 || index >= CELLS) throw new IndexOutOfBoundsException("Planner cell: " + index);
    }
}
