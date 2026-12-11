// Compile-only stub of a Fabric API 26.1 to 26.3 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.entity.event.v1;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.util.EventResult;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;

public final class EntitySleepEvents {
    public static final Event<AllowSleeping> ALLOW_SLEEPING = null;

    private EntitySleepEvents() {}

    public interface AllowSleeping {
        Player.BedSleepingProblem allowSleep(Player player, BlockPos sleepingPos);
    }

    public interface AllowBed {
        EventResult allowBed(LivingEntity entity, BlockPos sleepingPos, BlockState state, boolean vanillaResult);
    }

    public interface AllowSleepTime {
        EventResult allowSleepTime(Player player, BlockPos sleepingPos, boolean vanillaResult);
    }

    public interface AllowNearbyMonsters {
        EventResult allowNearbyMonsters(Player player, BlockPos sleepingPos, boolean vanillaResult);
    }
}
