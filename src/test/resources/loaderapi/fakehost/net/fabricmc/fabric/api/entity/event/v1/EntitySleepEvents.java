package net.fabricmc.fabric.api.entity.event.v1;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.util.EventResult;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;

/** The two sleep events whose answer became an EventResult in Fabric API 26.1; the first answer that is not PASS wins. */
public final class EntitySleepEvents {
    public static final Event<AllowBed> ALLOW_BED = EventFactory.createArrayBacked(AllowBed.class,
            listeners -> (entity, pos, state, vanillaResult) -> {
                for (AllowBed listener : listeners) {
                    EventResult result = listener.allowBed(entity, pos, state, vanillaResult);
                    if (result != EventResult.PASS) return result;
                }
                return EventResult.PASS;
            });

    public static final Event<AllowNearbyMonsters> ALLOW_NEARBY_MONSTERS = EventFactory.createArrayBacked(
            AllowNearbyMonsters.class, listeners -> (player, pos, vanillaResult) -> {
                for (AllowNearbyMonsters listener : listeners) {
                    EventResult result = listener.allowNearbyMonsters(player, pos, vanillaResult);
                    if (result != EventResult.PASS) return result;
                }
                return EventResult.PASS;
            });

    private EntitySleepEvents() {}

    @FunctionalInterface
    public interface AllowBed {
        EventResult allowBed(LivingEntity entity, BlockPos sleepingPos, BlockState state, boolean vanillaResult);
    }

    @FunctionalInterface
    public interface AllowNearbyMonsters {
        EventResult allowNearbyMonsters(Player player, BlockPos sleepingPos, boolean vanillaResult);
    }
}
