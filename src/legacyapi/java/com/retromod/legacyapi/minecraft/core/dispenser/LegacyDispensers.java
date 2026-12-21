/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.dispenser;

import com.retromod.legacyapi.forge.LegacySharedSlots;
import java.util.AbstractMap;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BiFunction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentInitializers;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseBehavior;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;

/** 26.3's item dispenser registry, {@code DispenserBlock.registerBehavior} and {@code DISPENSER_REGISTRY}, on 26.4's per-item behaviors. */
public final class LegacyDispensers {

    // Every mod's copy shares these, as 26.3 had one registry. A behavior is kept as a JDK function so any copy can run it.
    private static final Map<Item, BiFunction<BlockSource, ItemStack, ItemStack>> REGISTERED =
            shared("dispense.registered", () -> Collections.synchronizedMap(new IdentityHashMap<>()));
    // The items whose dispense component already runs REGISTERED, and the ones still waiting for a registry key.
    private static final Set<Item> ROUTED = shared("dispense.routed", () -> Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>())));
    private static final Set<Item> WAITING = shared("dispense.waiting", () -> Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>())));
    /** The function every copy's NOOP stands for, so a no-op registered by one mod is one in every copy. */
    static final BiFunction<BlockSource, ItemStack, ItemStack> NOOP = shared("dispense.noop", () -> (source, stack) -> stack);
    // Set while 26.4's own behaviors are worked out, so the routing set up below steps aside.
    private static final ThreadLocal<Boolean> VANILLA_PASS = shared("dispense.vanilla-pass", ThreadLocal::new);
    // 26.4's own behaviors of the routed items, worked out once per set of registries.
    private static final Map<HolderLookup.Provider, Map<Item, List<DispenseBehavior>>> VANILLA =
            shared("dispense.vanilla", () -> Collections.synchronizedMap(new WeakHashMap<>()));

    private static final Map<Item, LegacyDispenseItemBehavior> VIEW = new RegistryView();

    private LegacyDispensers() {}

    /** {@code DispenserBlock.registerBehavior(item, behavior)}: the behavior runs when a dispenser fires the item, as on 26.3. */
    public static void registerBehavior(ItemLike itemLike, LegacyDispenseItemBehavior behavior) {
        Item item = itemLike.asItem();
        REGISTERED.put(item, asFunction(behavior));
        route(item);
        routeWaiting();
    }

    /** {@code DispenserBlock.registerProjectileBehavior(item)}: the item is fired as a projectile. */
    public static void registerProjectileBehavior(ItemLike item) {
        registerBehavior(item, new LegacyProjectileDispenseBehavior(item.asItem()));
    }

    /** A read of {@code DispenserBlock.DISPENSER_REGISTRY}: old behaviors by item, and 26.4's own for the others. */
    public static Map<Item, LegacyDispenseItemBehavior> registry() {
        return VIEW;
    }

    static LegacyDispenseItemBehavior noopBehavior() {
        return new LegacyFunctionBehavior(NOOP);
    }

    static BiFunction<BlockSource, ItemStack, ItemStack> registered(Item item) {
        return REGISTERED.get(item);
    }

    /** The behavior an old caller gets for {@code item}: its old one, or one that runs 26.4's own behaviors for it. */
    static LegacyDispenseItemBehavior behavior(Item item) {
        BiFunction<BlockSource, ItemStack, ItemStack> registered = REGISTERED.get(item);
        return registered != null ? new LegacyFunctionBehavior(registered) : new LegacyVanillaDispenseBehavior(item);
    }

    /** 26.4's own behaviors for {@code stack}, without any old behavior a mod put over them. */
    static List<DispenseBehavior> vanillaBehaviors(ItemStack stack, HolderLookup.Provider registries) {
        Item item = stack.getItem();
        if (!ROUTED.contains(item)) {
            Holder<List<DispenseBehavior>> own = stack.get(DataComponents.DISPENSE_BEHAVIOR);
            return own != null ? own.value() : List.of();
        }
        Map<Item, List<DispenseBehavior>> computed = VANILLA.computeIfAbsent(registries, LegacyDispensers::computeVanilla);
        return computed.getOrDefault(item, List.of());
    }

    // Runs every component initializer again with the routing switched off, and keeps the routed items' behaviors.
    private static Map<Item, List<DispenseBehavior>> computeVanilla(HolderLookup.Provider registries) {
        Map<Item, List<DispenseBehavior>> vanilla = new IdentityHashMap<>();
        VANILLA_PASS.set(Boolean.TRUE);
        try {
            for (DataComponentInitializers.PendingComponents<?> pending : BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(registries)) {
                pending.forEach((holder, components) -> {
                    if (holder.value() instanceof Item item && ROUTED.contains(item)) {
                        Holder<List<DispenseBehavior>> own = components.get(DataComponents.DISPENSE_BEHAVIOR);
                        vanilla.put(item, own != null ? own.value() : List.of());
                    }
                });
            }
        } finally {
            VANILLA_PASS.remove();
        }
        return vanilla;
    }

    // Wraps a behavior once: another copy's wrapper hands back the function it already holds.
    private static BiFunction<BlockSource, ItemStack, ItemStack> asFunction(LegacyDispenseItemBehavior behavior) {
        if (behavior instanceof LegacyFunctionBehavior function) return function.function();
        return behavior::dispense;
    }

    // Gives the item a dispense component that runs REGISTERED, once; an item not yet registered waits for its key.
    private static void route(Item item) {
        if (ROUTED.contains(item)) return;
        ResourceKey<Item> key;
        try {
            key = item.builtInRegistryHolder().key();
        } catch (IllegalStateException unregistered) {
            WAITING.add(item);
            return;
        }
        if (!ROUTED.add(item)) return;
        WAITING.remove(item);
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.add(key, (builder, registries, ignored) -> {
            if (Boolean.TRUE.equals(VANILLA_PASS.get())) return;
            builder.set(DataComponents.DISPENSE_BEHAVIOR,
                    Holder.<List<DispenseBehavior>>direct(List.<DispenseBehavior>of(new LegacyDispenseAdapter(item))));
        });
    }

    private static void routeWaiting() {
        Set<Item> waiting;
        synchronized (WAITING) {
            waiting = new HashSet<>(WAITING);
        }
        for (Item item : waiting) route(item);
    }

    @SuppressWarnings("unchecked")
    private static <T> T shared(String name, java.util.function.Supplier<? extends T> create) {
        return (T) LegacySharedSlots.get(name, 1, Object.class, create);
    }

    /** {@code DISPENSER_REGISTRY} as a map: a put registers, a get answers as {@link #behavior} does. */
    private static final class RegistryView extends AbstractMap<Item, LegacyDispenseItemBehavior> {

        @Override
        public LegacyDispenseItemBehavior get(Object key) {
            return key instanceof Item item ? behavior(item) : null;
        }

        @Override
        public LegacyDispenseItemBehavior put(Item item, LegacyDispenseItemBehavior behavior) {
            LegacyDispenseItemBehavior previous = behavior(item);
            registerBehavior(item, behavior);
            return previous;
        }

        @Override
        public boolean containsKey(Object key) {
            return REGISTERED.containsKey(key);
        }

        @Override
        public Set<Entry<Item, LegacyDispenseItemBehavior>> entrySet() {
            Map<Item, LegacyDispenseItemBehavior> copy = new LinkedHashMap<>();
            synchronized (REGISTERED) {
                REGISTERED.forEach((item, function) -> copy.put(item, new LegacyFunctionBehavior(function)));
            }
            return Collections.unmodifiableMap(copy).entrySet();
        }
    }
}
