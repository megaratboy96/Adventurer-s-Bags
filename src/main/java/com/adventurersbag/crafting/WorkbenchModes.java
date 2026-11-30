package com.adventurersbag.crafting;

import com.adventurersbag.config.BagConfigFiles;

/** Shared client/server ordering: crafting, uncrafting, disenchanting. */
public final class WorkbenchModes {
    private WorkbenchModes(){}
    public static boolean enabled(int recyclingMode){
        return !BagConfigFiles.SPEC.isLoaded() || (recyclingMode==0
                ? BagConfigFiles.UNCRAFT_ENABLED.get():BagConfigFiles.DISENCHANT_ENABLED.get());
    }
    public static int nextAction(int current){return nextAction(current,enabled(0),enabled(1));}
    public static int nextAction(int current,boolean uncraft,boolean disenchant){
        for(int step=1;step<=3;step++){
            int next=Math.floorMod(current+step,3);
            if(next==0)return 5;
            if(next==1&&uncraft)return 3;
            if(next==2&&disenchant)return 4;
        }
        return 5;
    }
    public static int icon(int action){return action==3?13:action==4?14:15;}
    public static String tooltip(int action){return action==3?"Switch to uncrafting":action==4?"Switch to disenchanting":"Switch to crafting";}
}
