/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.content;

import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;
import com.retromod.loaderapi.fabric.v26.content.shared.LegacyFuelBuildCallback;
import com.retromod.loaderapi.fabric.v26.content.shared.LegacyFuelExclusionsCallback;
import com.retromod.loaderapi.fabric.v26.content.shared.LegacyFuelValueContext;
import com.retromod.loaderapi.fabric.v26.content.shared.LegacyFuelValues;
import com.retromod.loaderapi.fabric.v26.content.shared.LegacyFuelValuesBuilder;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;

import java.util.LinkedHashMap;
import java.util.Map;

/** Serves the old fuel table and Fabric API's fuel events on hosts that keep fuel in the cooking_fuel item component. */
public final class LegacyFuelTables {

    // 26.1's fuel table gave burn times for a furnace's 200 tick smelt time, which the old event context reported.
    static final int BASE_SMELT_TIME = 200;
    // The old builder kept its table in this fastutil map, which old mods widen and edit directly.
    static final Member NEW_TABLE = Member.constructor("it/unimi/dsi/fastutil/objects/Object2IntLinkedOpenHashMap", "()V");
    static final Member SERVER_OVERWORLD = Member.virtual("net/minecraft/server/MinecraftServer", "overworld",
            "()Lnet/minecraft/server/level/ServerLevel;");
    private static final String LEVEL = "net/minecraft/world/level/Level";
    private static final String SERVER = "net/minecraft/server/MinecraftServer";
    private static final String BLOCK_ENTITY = "net/minecraft/world/level/block/entity/BlockEntity";

    private static Event<LegacyFuelBuildCallback> buildEvent;
    private static Event<LegacyFuelExclusionsCallback> exclusionsEvent;

    private LegacyFuelTables() {}

    // ---- The old fuel events -------------------------------------------------------------------

    /** The old {@code BUILD} event, which Retromod fires each time the host builds item components. */
    public static synchronized Event<LegacyFuelBuildCallback> buildEvent() {
        if (buildEvent == null) {
            // EventFactory's standard array-backed invoker, as in LegacyBrewing: each callback in turn.
            buildEvent = EventFactory.createArrayBacked(LegacyFuelBuildCallback.class, callbacks -> (builder, context) -> {
                for (LegacyFuelBuildCallback callback : callbacks) callback.build(builder, context);
            });
            LegacyContentRegistries.listenForFuelEvents();
        }
        return buildEvent;
    }

    /** The old {@code EXCLUSIONS} event, fired right after {@code BUILD} with the same builder. */
    public static synchronized Event<LegacyFuelExclusionsCallback> exclusionsEvent() {
        if (exclusionsEvent == null) {
            // The same standard array-backed invoker.
            exclusionsEvent = EventFactory.createArrayBacked(LegacyFuelExclusionsCallback.class, callbacks -> (builder, context) -> {
                for (LegacyFuelExclusionsCallback callback : callbacks) callback.buildExclusions(builder, context);
            });
            LegacyContentRegistries.listenForFuelEvents();
        }
        return exclusionsEvent;
    }

    /** Runs both events with one fresh builder; answers its table of items to burn times, in the order they were added. */
    static Map<Object, Integer> collectEventFuels() {
        Event<LegacyFuelBuildCallback> build;
        Event<LegacyFuelExclusionsCallback> exclusions;
        synchronized (LegacyFuelTables.class) {
            build = buildEvent;
            exclusions = exclusionsEvent;
        }
        if (build == null && exclusions == null) return Map.of();
        Builder builder = new Builder();
        Context context = new Context();
        // A callback that throws stops the build here, as it stopped the old table's build.
        if (build != null) build.invoker().build(builder, context);
        if (exclusions != null) exclusions.invoker().buildExclusions(builder, context);
        return new LinkedHashMap<>(builder.table);
    }

    /** The builder old mods fill: their items and burn times, starting empty each build. */
    static final class Builder implements LegacyFuelValuesBuilder {
        @SuppressWarnings("unchecked")
        final Map<Object, Integer> table = (Map<Object, Integer>) LegacyContentRegistries.call(HostLink.require(NEW_TABLE));

        /** The table, which old mods read as the builder's {@code values} field. */
        @Override
        public Object get() {
            return table;
        }
    }

    /** The old event context. */
    static final class Context implements LegacyFuelValueContext {
        @Override
        public int baseSmeltTime() {
            return BASE_SMELT_TIME;
        }
    }

    /** Old {@code FuelValues.Builder.add(ItemLike, int)}: the item burns for {@code ticks}, the last call for an item wins. */
    public static LegacyFuelValuesBuilder add(Object builder, Object itemLike, int ticks) {
        Builder own = (Builder) builder;
        own.table.put(LegacyContentRegistries.call(HostLink.require(LegacyContentRegistries.AS_ITEM), itemLike), ticks);
        return own;
    }

    // ---- The old fuel table --------------------------------------------------------------------

    /** The old table a level, server, client connection or furnace handed out; it reads each item's cooking fuel component. */
    record Table(Object owner) implements LegacyFuelValues {
        @Override
        public Object get() {
            return owner;
        }
    }

    /** Old {@code fuelValues()} of a level, a server or a client connection: the table bound to its world, where it has one. */
    public static LegacyFuelValues fuelValues(Object owner) {
        // A server world can work out burn times that depend on the furnace; a client world and a connection cannot.
        if (HostLink.type(LEVEL).filter(level -> level.isInstance(owner)).isPresent()) return new Table(owner);
        if (HostLink.type(SERVER).filter(server -> server.isInstance(owner)).isPresent()) {
            return new Table(LegacyContentRegistries.call(HostLink.require(SERVER_OVERWORLD), owner));
        }
        return new Table(null);
    }

    /** The table a furnace's own burn time read uses: bound to the furnace while it stands in {@code level}. */
    public static LegacyFuelValues furnaceFuelValues(Object furnace, Object level) {
        // The furnace's block decides a fast burn time, so the read needs the furnace itself, in the level the host passed.
        boolean inLevel = level != null && HostLink.type(BLOCK_ENTITY).filter(type -> type.isInstance(furnace)).isPresent()
                && level == LegacyContentRegistries.call(HostLink.require(LegacyBlockEntitySync.GET_LEVEL), furnace);
        return inLevel ? new Table(furnace) : fuelValues(level);
    }

    /** Old {@code FuelValues.vanillaBurnTimes(registries, features)}: a table bound to no world. */
    public static LegacyFuelValues vanillaBurnTimes(Object registries, Object features) {
        return new Table(null);
    }

    /** Forgets the events, for tests that start a fresh host. */
    static synchronized void resetForTesting() {
        buildEvent = null;
        exclusionsEvent = null;
    }
}
