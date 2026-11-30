package com.adventurersbag.treasure;

import com.adventurersbag.config.BagConfigFiles;

public final class TreasureConfig {
    public static boolean allowsTreasureTransfers() {
        return TreasureTransport.MANUAL_TRANSFERS_ENABLED && (!BagConfigFiles.SPEC.isLoaded() || BagConfigFiles.TREASURE_TRANSFERS.get());
    }

    public static boolean allowsStructureMoves() {
        return TreasureTransport.MANUAL_TRANSFERS_ENABLED && (!BagConfigFiles.SPEC.isLoaded() || BagConfigFiles.STRUCTURE_MOVES.get());
    }

    private TreasureConfig() { }
}
