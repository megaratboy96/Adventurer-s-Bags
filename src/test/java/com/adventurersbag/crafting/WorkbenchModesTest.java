package com.adventurersbag.crafting;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkbenchModesTest {
    @Test void defaultCycleKeepsAllThreeModes(){
        assertEquals(3,WorkbenchModes.nextAction(0,true,true));
        assertEquals(4,WorkbenchModes.nextAction(1,true,true));
        assertEquals(5,WorkbenchModes.nextAction(2,true,true));
    }
    @Test void disabledModesAreSkippedAndCraftingNeverDisappears(){
        assertEquals(4,WorkbenchModes.nextAction(0,false,true));
        assertEquals(3,WorkbenchModes.nextAction(0,true,false));
        assertEquals(5,WorkbenchModes.nextAction(1,true,false));
        for(int current=0;current<3;current++)assertEquals(5,WorkbenchModes.nextAction(current,false,false));
        for(boolean uncraft:new boolean[]{false,true})for(boolean disenchant:new boolean[]{false,true})for(int current=0;current<3;current++){
            int action=WorkbenchModes.nextAction(current,uncraft,disenchant);
            assertTrue(action==5||action==3&&uncraft||action==4&&disenchant);
        }
    }
}
