// Compile-only stub of a Fabric API 26.1 to 26.3 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.entity.event.v1;

import net.fabricmc.fabric.api.util.EventResult;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;

public final class EntitySleepEvents {
    private EntitySleepEvents() {}

    public interface AllowBed {
        EventResult allowBed(LivingEntity entity, BlockPos sleepingPos, BlockState state, boolean vanillaResult);
    }

    public interface AllowNearbyMonsters {
        EventResult allowNearbyMonsters(Player player, BlockPos sleepingPos, boolean vanillaResult);
    }
}
