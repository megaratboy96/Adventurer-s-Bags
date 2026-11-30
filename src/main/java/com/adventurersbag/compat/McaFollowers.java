package com.adventurersbag.compat;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;

/** MCA's nonpersistent following memory must be rebound after dimension travel. */
public final class McaFollowers {
    private static final ResourceLocation FOLLOWING = ResourceLocation.fromNamespaceAndPath("mca", "player_following_memory");
    private McaFollowers() {}

    @SuppressWarnings("unchecked")
    private static MemoryModuleType<Object> memory(Mob mob) {
        if (!"mca".equals(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getNamespace())) return null;
        var type = BuiltInRegistries.MEMORY_MODULE_TYPE.getOptional(FOLLOWING).orElse(null);
        if (type == null || !mob.getBrain().checkMemory(type, MemoryStatus.REGISTERED)) return null;
        return (MemoryModuleType<Object>) type;
    }

    public static boolean follows(Mob mob, ServerPlayer player) {
        var type = memory(mob);
        return type != null && mob.getBrain().getMemory(type).filter(value -> value == player).isPresent();
    }

    public static void resume(Mob mob, ServerPlayer player) {
        var type = memory(mob);
        if (type == null) return;
        mob.getNavigation().stop();
        // MCA's Follow command resets/rebuilds its behavior tasks as well as
        // setting the player memory. Memory alone leaves its roaming AI active.
        if (!restartFollowing(mob, player)) mob.getBrain().setMemory(type, (Object) player);
    }

    private record FollowCommand(java.lang.reflect.Method brain, java.lang.reflect.Method command, Object follow) {}
    private static final ClassValue<java.util.Optional<FollowCommand>> COMMANDS = new ClassValue<>() {
        @Override protected java.util.Optional<FollowCommand> computeValue(Class<?> type) {
            try {
                var getter = type.getMethod("getVillagerBrain");
                for (var method : getter.getReturnType().getMethods()) {
                    if (!method.getName().equals("setMoveState") || method.getParameterCount() != 2
                            || method.getParameterTypes()[1] != net.minecraft.world.entity.player.Player.class
                            || !method.getParameterTypes()[0].isEnum()) continue;
                    for (var state : method.getParameterTypes()[0].getEnumConstants()) {
                        if (((Enum<?>) state).name().equals("FOLLOW"))
                            return java.util.Optional.of(new FollowCommand(getter, method, state));
                    }
                }
            } catch (ReflectiveOperationException | LinkageError ignored) { }
            return java.util.Optional.empty();
        }
    };

    static boolean restartFollowing(Object villager, net.minecraft.world.entity.player.Player player) {
        var command = COMMANDS.get(villager.getClass()).orElse(null);
        if (command == null) return false;
        try {
            command.command.invoke(command.brain.invoke(villager), command.follow, player);
            return true;
        } catch (ReflectiveOperationException | LinkageError failure) {
            com.adventurersbag.AdventurersBagMod.LOGGER.warn("Could not restart MCA follow behavior after bag travel", failure);
            return false;
        }
    }
}
