package com.adventurersbag.dimension;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class BagBiomeDiagnosticsTest {
    @Test void samplePositionsStayInsideOneChunk() {
        assertArrayEquals(new int[]{1,5,9,13}, BagBiomeDiagnostics.SAMPLE_OFFSETS);
        for (int offset : BagBiomeDiagnostics.SAMPLE_OFFSETS) {
            assertTrue(offset >= 0 && offset < 16);
        }
    }

    @Test void diagnosticMessagesIndicateMismatchWithoutMutating() {
        String[][] stored = new String[4][4];
        String[][] sampled = new String[4][4];
        for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
            stored[z][x] = "minecraft:snowy_plains";
            sampled[z][x] = "minecraft:snowy_plains";
        }
        sampled[0][0] = "minecraft:desert";
        var result = new BagBiomeDiagnostics.Result(3, -1, 65, stored, sampled, 1);
        List<String> messages = BagBiomeDiagnostics.summarize(result);
        assertTrue(messages.get(0).contains("1/16"));
        assertTrue(messages.stream().anyMatch(s -> s.contains("snowy_plains -> desert")));
        assertTrue(messages.get(messages.size() - 1).contains("read-only"));
    }
}
