/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.pick;

import com.retromod.legacyapi.forge.LegacySharedSlots;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.event.player.PlayerPickItemEvents;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** The old pick block events, shared by every mod and run from Fabric API's server pick events, which took over in 1.21.4. */
public final class LegacyPickEvents {

    // Each translated jar has its own copy of these classes. The copies meet in lists of JDK functions under these keys,
    // so any mod's old invoker reaches every mod's callbacks, and one copy per process listens to the host.
    private static final int PROTOCOL = 1;
    private static final List<Function<Object[], Object>> GATHERERS = shared("fabric.pick.gather");
    private static final List<Function<Object[], Object>> APPLIERS = shared("fabric.pick.apply");
    private static final List<Function<Object[], Object>> PICKERS = shared("fabric.pick.pick");
    private static final String HOST_LISTENER = "fabric.pick.listener";

    /** Every mod's gather callbacks: the first non-empty stack wins, as the old invoker did. */
    static final Event<LegacyClientPickBlockGatherCallback> GATHER = EventFactory.createArrayBacked(
            LegacyClientPickBlockGatherCallback.class, Gatherers::new);

    /** Every mod's apply callbacks: each gets the stack the one before it returned. */
    static final Event<LegacyClientPickBlockApplyCallback> APPLY = EventFactory.createArrayBacked(
            LegacyClientPickBlockApplyCallback.class, Appliers::new);

    /** Every mod's 1.16 callbacks: each may change the stack in the container, and false from any of them cancels. */
    static final Event<LegacyClientPickBlockCallback> PICK = EventFactory.createArrayBacked(
            LegacyClientPickBlockCallback.class, Pickers::new);

    // An old pick-aware entity is found by its method, so an entity that implements any mod's copy of the interface counts.
    private static final ClassValue<Optional<Method>> PICKED_STACK = new ClassValue<>() {
        @Override
        protected Optional<Method> computeValue(Class<?> type) {
            try {
                Method method = type.getMethod("getPickedStack", Player.class, HitResult.class);
                if (!ItemStack.class.isAssignableFrom(method.getReturnType())) return Optional.empty();
                // A mod's entity class need not be public.
                method.trySetAccessible();
                return Optional.of(method);
            } catch (NoSuchMethodException e) {
                return Optional.empty();
            }
        }
    };

    static {
        // This copy's callbacks join the shared lists, read through its current invokers.
        GATHERERS.add(args -> GATHER.invoker() instanceof Gatherers own ? own.here(args) : null);
        APPLIERS.add(args -> APPLY.invoker() instanceof Appliers own ? own.here(args) : args[2]);
        PICKERS.add(args -> PICK.invoker() instanceof Pickers own ? own.here(args) : args[2]);
        listenToHost();
    }

    private LegacyPickEvents() {}

    /** The stack the old events settle on, or null to leave the pick to the host; {@code own} counts as gathered. */
    static ItemStack pick(Player player, HitResult hit, ItemStack own, Supplier<ItemStack> vanilla) {
        ItemStack gathered = GATHER.invoker().pick(player, hit);
        if (gathered.isEmpty()) gathered = orEmpty(own);
        ItemStack base = gathered.isEmpty() ? orEmpty(vanilla.get()) : gathered;
        // The callbacks get a copy, so a change one makes in place still differs from the base afterwards.
        LegacyClientPickBlockCallback.Container container = new LegacyClientPickBlockCallback.Container(base.copy());
        if (!PICK.invoker().pick(player, hit, container)) return ItemStack.EMPTY;
        ItemStack applied = orEmpty(APPLY.invoker().pick(player, hit, orEmpty(container.getStack())));
        if (!ItemStack.matches(applied, base)) return applied;
        return gathered.isEmpty() ? null : gathered;
    }

    /** Listens to the host's pick events, unless another mod's copy in this process already does. */
    private static void listenToHost() {
        AtomicBoolean claimed = LegacySharedSlots.get(HOST_LISTENER, PROTOCOL, AtomicBoolean.class, AtomicBoolean::new);
        if (!claimed.compareAndSet(false, true)) return;
        PlayerPickItemEvents.BLOCK.register((player, pos, state, includeData) -> pick(player,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false), ItemStack.EMPTY,
                () -> state.getCloneItemStack(levelReader(player), pos, includeData)));
        PlayerPickItemEvents.ENTITY.register((player, entity, includeData) -> pick(player, new EntityHitResult(entity),
                ownStack(player, entity), entity::getPickResult));
    }

    /** The stack an old pick-aware entity names, or empty for any other entity. */
    private static ItemStack ownStack(ServerPlayer player, Entity entity) {
        Optional<Method> method = PICKED_STACK.get(entity.getClass());
        if (method.isEmpty()) return ItemStack.EMPTY;
        try {
            return orEmpty((ItemStack) method.get().invoke(entity, player, new EntityHitResult(entity)));
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Retromod could not ask " + entity + " for its picked stack", e);
        } catch (InvocationTargetException e) {
            // The entity's own failure goes on as it is, as a direct call's would.
            if (e.getCause() instanceof RuntimeException failure) throw failure;
            if (e.getCause() instanceof Error error) throw error;
            throw new IllegalStateException(e.getCause());
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Function<Object[], Object>> shared(String name) {
        return LegacySharedSlots.get(name, PROTOCOL, List.class, CopyOnWriteArrayList::new);
    }

    private static ItemStack orEmpty(ItemStack stack) {
        return stack == null ? ItemStack.EMPTY : stack;
    }

    // Level is a LevelReader on the host; the compile stubs leave that out.
    private static LevelReader levelReader(ServerPlayer player) {
        return (LevelReader) (Object) player.level();
    }

    // The invoker of this copy's gather event: it asks every mod, and holds this copy's callbacks for the shared list.
    private record Gatherers(LegacyClientPickBlockGatherCallback[] callbacks) implements LegacyClientPickBlockGatherCallback {
        @Override
        public ItemStack pick(Player player, HitResult result) {
            for (Function<Object[], Object> copy : GATHERERS) {
                Object stack = copy.apply(new Object[]{player, result});
                if (stack != null) return (ItemStack) stack;
            }
            return ItemStack.EMPTY;
        }

        // This copy's callbacks only: the first non-empty stack, or null.
        Object here(Object[] args) {
            for (LegacyClientPickBlockGatherCallback callback : callbacks) {
                ItemStack stack = callback.pick((Player) args[0], (HitResult) args[1]);
                if (stack != null && !stack.isEmpty()) return stack;
            }
            return null;
        }
    }

    // The invoker of this copy's apply event: every mod's callbacks in turn, each on the stack the one before returned.
    private record Appliers(LegacyClientPickBlockApplyCallback[] callbacks) implements LegacyClientPickBlockApplyCallback {
        @Override
        public ItemStack pick(Player player, HitResult result, ItemStack stack) {
            Object current = stack;
            for (Function<Object[], Object> copy : APPLIERS) {
                current = copy.apply(new Object[]{player, result, current});
            }
            return (ItemStack) current;
        }

        Object here(Object[] args) {
            ItemStack current = (ItemStack) args[2];
            for (LegacyClientPickBlockApplyCallback callback : callbacks) {
                current = callback.pick((Player) args[0], (HitResult) args[1], current);
            }
            return current;
        }
    }

    // The invoker of this copy's 1.16 event: every mod's callbacks, each through a container of its own copy's class.
    private record Pickers(LegacyClientPickBlockCallback[] callbacks) implements LegacyClientPickBlockCallback {
        @Override
        public boolean pick(Player player, HitResult result, Container container) {
            for (Function<Object[], Object> copy : PICKERS) {
                Object stack = copy.apply(new Object[]{player, result, container.getStack()});
                // A copy answers null when one of its callbacks cancelled.
                if (stack == null) return false;
                container.setStack((ItemStack) stack);
            }
            return true;
        }

        Object here(Object[] args) {
            Container container = new Container((ItemStack) args[2]);
            for (LegacyClientPickBlockCallback callback : callbacks) {
                if (!callback.pick((Player) args[0], (HitResult) args[1], container)) return null;
            }
            return orEmpty(container.getStack());
        }
    }
}
