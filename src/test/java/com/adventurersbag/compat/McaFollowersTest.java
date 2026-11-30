package com.adventurersbag.compat;

import net.minecraft.world.entity.player.Player;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class McaFollowersTest {
    public enum MoveState { MOVE, STAY, FOLLOW }
    public static final class NativeBrain {
        MoveState state = MoveState.MOVE;
        boolean tasksRestarted;
        Player target;
        public void setMoveState(MoveState state, Player target) {
            this.state = state;
            this.target = target;
            tasksRestarted = true;
        }
    }
    public static final class Villager {
        final NativeBrain brain = new NativeBrain();
        public NativeBrain getVillagerBrain() { return brain; }
    }

    @Test void resumingCallsNativeFollowCommandInsteadOfOnlyUpdatingMemory() {
        var villager = new Villager();
        assertTrue(McaFollowers.restartFollowing(villager, null));
        assertEquals(MoveState.FOLLOW, villager.brain.state);
        assertTrue(villager.brain.tasksRestarted);
        villager.brain.state = MoveState.STAY;
        villager.brain.tasksRestarted = false;
        assertTrue(McaFollowers.restartFollowing(villager, null));
        assertEquals(MoveState.FOLLOW, villager.brain.state);
        assertTrue(villager.brain.tasksRestarted);
    }

    @Test void absentOptionalApiDoesNotCrashTravel() {
        assertFalse(McaFollowers.restartFollowing(new Object(), null));
    }
}
