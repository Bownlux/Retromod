/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.entity;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Optional;
import net.fabricmc.fabric.api.entity.event.v1.EntitySleepEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.util.EventResult;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/** Fabric API's old {@code EntitySleepEvents.ALLOW_SLEEP_TIME}, which 26.1 dropped when the bed rule took over sleep times. */
public final class LegacySleepTimeEvents {

    /** The first answer that is not PASS wins, as the old invoker did. */
    public static final Event<EntitySleepEvents.AllowSleepTime> ALLOW_SLEEP_TIME = EventFactory.createArrayBacked(
            EntitySleepEvents.AllowSleepTime.class, callbacks -> (player, pos, vanillaResult) -> {
                for (EntitySleepEvents.AllowSleepTime callback : callbacks) {
                    EventResult result = callback.allowSleepTime(player, pos, vanillaResult);
                    if (result != EventResult.PASS) return result;
                }
                return EventResult.PASS;
            });

    // 26.3 and newer give each bed block its own rule, as a straw bed has one. The method is found by name, because
    // this class also runs on 26.1 and 26.2, which have neither the method nor AbstractBedBlock.
    private static final ClassValue<Optional<Method>> BED_BLOCK_RULE = new ClassValue<>() {
        @Override
        protected Optional<Method> computeValue(Class<?> block) {
            try {
                Method method = block.getMethod("getBedRule", Level.class, BlockPos.class);
                if (!BedRule.class.isAssignableFrom(method.getReturnType())) return Optional.empty();
                // A mod's bed class need not be public.
                method.trySetAccessible();
                return Optional.of(method);
            } catch (NoSuchMethodException e) {
                return Optional.empty();
            }
        }
    };

    // Each mod's copy of the event hears sleep attempts through its own host listener, added once.
    static {
        EntitySleepEvents.ALLOW_SLEEPING.register(LegacySleepTimeEvents::allowSleeping);
    }

    private LegacySleepTimeEvents() {}

    /** The host's sleep check: an old callback can refuse a time the bed rule allows, but cannot allow one it refuses. */
    static Player.BedSleepingProblem allowSleeping(Player player, BlockPos pos) {
        Level level = player.level();
        // The old vanilla result was whether the time allowed sleep, which the bed's rule decides now.
        BedRule rule = bedRule(level, pos);
        boolean vanillaResult = rule == null || rule.canSleep(level);
        EventResult result = ALLOW_SLEEP_TIME.invoker().allowSleepTime(player, pos, vanillaResult);
        if (result == EventResult.DENY) return new Player.BedSleepingProblem(Component.translatable("block.minecraft.bed.no_sleep"));
        // Sleeping when the bed rule refuses needs a change to the rule itself, which an old callback cannot make.
        if (result == EventResult.ALLOW && !vanillaResult) {
            LegacyLog.warnOnce("legacy-sleep-time-allow", "A mod built for an older Fabric API allows sleeping at a time "
                    + "the bed rule refuses. 26.x decides sleep times through the bed rule, so the player cannot sleep now.");
        }
        return null;
    }

    /** The rule vanilla checks for the bed at {@code pos}: the bed block's own from 26.3, else the one at the position. */
    static BedRule bedRule(Level level, BlockPos pos) {
        Block block = level.getBlockState(pos).getBlock();
        Optional<Method> own = BED_BLOCK_RULE.get(block.getClass());
        if (own.isEmpty()) return level.environmentAttributes().getValue(EnvironmentAttributes.BED_RULE, pos);
        try {
            return (BedRule) own.get().invoke(block, level, pos);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Retromod could not read the bed rule of " + block, e);
        } catch (InvocationTargetException e) {
            // The bed's own failure goes on as it is, as when vanilla asks.
            if (e.getCause() instanceof RuntimeException failure) throw failure;
            if (e.getCause() instanceof Error error) throw error;
            throw new IllegalStateException(e.getCause());
        }
    }
}
