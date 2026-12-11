/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.loot;

import com.retromod.loaderapi.fabric.v26.HostLink;
import com.retromod.loaderapi.fabric.v26.HostLink.Member;
import com.retromod.loaderapi.fabric.v26.loot.shared.LegacyLootLoaded;
import com.retromod.loaderapi.fabric.v26.loot.shared.LegacyLootModify;
import com.retromod.loaderapi.fabric.v26.loot.shared.LegacyLootReplace;
import com.retromod.loaderapi.fabric.v26.loot.shared.LegacyLootTableLoadingCallback;
import com.retromod.loaderapi.fabric.v26.loot.shared.LegacyLootTableSetter;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/** Fires the old Fabric API loot table events (v1 and v2) from the host's v3 events. */
public final class LegacyLootEvents {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-LoaderApi");
    private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();

    private static final String EVENT = "Lnet/fabricmc/fabric/api/event/Event;";
    private static final String V3_EVENTS = "net/fabricmc/fabric/api/loot/v3/LootTableEvents";
    static final Member HOST_MODIFY = new Member(V3_EVENTS, "MODIFY", EVENT, true);
    static final Member HOST_REPLACE = new Member(V3_EVENTS, "REPLACE", EVENT, true);
    static final Member HOST_ALL_LOADED = new Member(V3_EVENTS, "ALL_LOADED", EVENT, true);
    static final String HOST_MODIFY_TYPE = V3_EVENTS + "$Modify";
    static final String HOST_REPLACE_TYPE = V3_EVENTS + "$Replace";
    static final String HOST_LOADED_TYPE = V3_EVENTS + "$Loaded";

    // Old callbacks before 1.20.5 named a table by its id; 26.x names it by its registry key.
    private static final String KEY = "net/minecraft/resources/ResourceKey";
    private static final String IDENTIFIER = "Lnet/minecraft/resources/Identifier;";
    static final Member KEY_ID = Member.virtual(KEY, "identifier", "()" + IDENTIFIER);
    static final Member KEY_CREATE = Member.staticMethod(KEY, "create", "(L" + KEY + ";" + IDENTIFIER + ")L" + KEY + ";");
    static final Member LOOT_TABLE_REGISTRY = new Member("net/minecraft/core/registries/Registries", "LOOT_TABLE",
            "L" + KEY + ";", true);

    /** What a 1.16 to 1.20 callback gets as its setter: 26.x builds the table in place, so a whole replacement is not kept. */
    private static final LegacyLootTableSetter SETTER = table -> warnOnce("loot-setter", "An old "
            + "LootTableLoadingCallback replaced a whole loot table. Retromod cannot do that from the host's "
            + "loot events, so the replacement is ignored and the pools added through the builder stay.");

    private LegacyLootEvents() {}

    // ---- Events -------------------------------------------------------------------------------

    /** The old v2 {@code MODIFY}, fed by the host's v3 {@code MODIFY}. */
    public static Event<LegacyLootModify> modifyEvent() {
        Event<LegacyLootModify> event = EventFactory.createArrayBacked(LegacyLootModify.class, ModifyInvoker::new);
        listenOnHost(HOST_MODIFY, HOST_MODIFY_TYPE, "modifyLootTable", "old loot table MODIFY callbacks", args -> {
            event.invoker().modifyLegacyLootTable(args[0], args[1], args[2]);
            return null;
        });
        return event;
    }

    /** The old v2 {@code REPLACE}, fed by the host's v3 {@code REPLACE}. */
    public static Event<LegacyLootReplace> replaceEvent() {
        Event<LegacyLootReplace> event = EventFactory.createArrayBacked(LegacyLootReplace.class, ReplaceInvoker::new);
        listenOnHost(HOST_REPLACE, HOST_REPLACE_TYPE, "replaceLootTable", "old loot table REPLACE callbacks",
                args -> event.invoker().replaceLegacyLootTable(args[0], args[1], args[2]));
        return event;
    }

    /** The old v2 {@code ALL_LOADED}, fed by the host's v3 {@code ALL_LOADED}. */
    public static Event<LegacyLootLoaded> loadedEvent() {
        Event<LegacyLootLoaded> event = EventFactory.createArrayBacked(LegacyLootLoaded.class, LoadedInvoker::new);
        listenOnHost(HOST_ALL_LOADED, HOST_LOADED_TYPE, "onLootTablesLoaded", "old loot table ALL_LOADED callbacks",
                args -> {
                    event.invoker().onLegacyLootTablesLoaded(args[0], args[1]);
                    return null;
                });
        return event;
    }

    /** The 1.16 to 1.20 {@code LootTableLoadingCallback.EVENT}, fed by the host's v3 {@code MODIFY} with the table's own builder. */
    public static Event<LegacyLootTableLoadingCallback> loadingEvent() {
        Event<LegacyLootTableLoadingCallback> event = EventFactory.createArrayBacked(
                LegacyLootTableLoadingCallback.class, LoadingInvoker::new);
        // The old event ran on every table before it was built, as v3 MODIFY does; no resource or loot manager is passed.
        listenOnHost(HOST_MODIFY, HOST_MODIFY_TYPE, "modifyLootTable", "old LootTableLoadingCallback callbacks", args -> {
            event.invoker().onLegacyLootTableLoading(null, null, tableId(args[0]), args[1], SETTER);
            return null;
        });
        return event;
    }

    // ---- One callback, whatever shape it was written in --------------------------------------

    /** Runs one modify callback with the 1.20.5 arguments. */
    public static void modify(Object callback, Object key, Object builder, Object source) {
        Shape shape = MODIFY_SHAPES.get(callback.getClass());
        switch (shape.kind) {
            case ERASED_KEY -> ((LegacyLootModify) callback).modifyLegacyLootTable(key, builder, source);
            case ERASED_ID -> ((LegacyLootModify) callback).modifyLegacyLootTableById(null, null, tableId(key),
                    builder, source);
            case TYPED_KEY -> invoke(shape.handle, callback, key, builder, source);
            case TYPED_ID -> invoke(shape.handle, callback, null, null, tableId(key), builder, source);
            default -> unserved(callback, "modifyLootTable");
        }
    }

    /** Runs one replace callback with the 1.20.5 arguments; null keeps the table. */
    public static Object replace(Object callback, Object key, Object table, Object source) {
        Shape shape = REPLACE_SHAPES.get(callback.getClass());
        return switch (shape.kind) {
            case ERASED_KEY -> ((LegacyLootReplace) callback).replaceLegacyLootTable(key, table, source);
            case ERASED_ID -> ((LegacyLootReplace) callback).replaceLegacyLootTableById(null, null, tableId(key),
                    table, source);
            case TYPED_KEY -> invoke(shape.handle, callback, key, table, source);
            case TYPED_ID -> invoke(shape.handle, callback, null, null, tableId(key), table, source);
            default -> {
                unserved(callback, "replaceLootTable");
                yield null;
            }
        };
    }

    /** Runs one loaded callback with the 1.20.5 arguments; an older one gets no loot manager. */
    public static void loaded(Object callback, Object resources, Object registry) {
        Shape shape = LOADED_SHAPES.get(callback.getClass());
        switch (shape.kind) {
            case ERASED_KEY -> ((LegacyLootLoaded) callback).onLegacyLootTablesLoaded(resources, registry);
            case ERASED_ID -> ((LegacyLootLoaded) callback).onLegacyLootTablesLoadedWithManager(resources, null);
            case TYPED_KEY -> invoke(shape.handle, callback, resources, registry);
            case TYPED_ID -> invoke(shape.handle, callback, resources, null);
            default -> unserved(callback, "onLootTablesLoaded");
        }
    }

    /** Runs one 1.16 to 1.20 loading callback that a class implements with its typed method. */
    public static void loading(Object callback, Object resources, Object lootManager, Object id, Object builder,
            Object setter) {
        Shape shape = LOADING_SHAPES.get(callback.getClass());
        if (shape.kind == Kind.TYPED_ID) {
            invoke(shape.handle, callback, resources, lootManager, id, builder, setter);
        } else {
            unserved(callback, "onLootTableLoading");
        }
    }

    /** The table's id for a key, as the callbacks before 1.20.5 took it. */
    public static Object tableId(Object key) {
        return key == null ? null : call(HostLink.require(KEY_ID), key);
    }

    /** The loot table key for an id, for a mod that fires the pre-1.20.5 invoker itself. */
    public static Object tableKey(Object id) {
        return id == null ? null : call(HostLink.require(KEY_CREATE), call(HostLink.require(LOOT_TABLE_REGISTRY)), id);
    }

    // ---- Invokers ----------------------------------------------------------------------------

    // Each callback runs while the server loads its data packs, where an exception stops the world from loading.
    // A callback that still reaches a removed API, or reads an argument 26.x no longer passes, is skipped and
    // reported once instead.

    private static final class ModifyInvoker implements LegacyLootModify {
        private final LegacyLootModify[] callbacks;

        ModifyInvoker(LegacyLootModify[] callbacks) {
            this.callbacks = callbacks;
        }

        @Override
        public void modifyLegacyLootTable(Object key, Object builder, Object source) {
            for (LegacyLootModify callback : callbacks) {
                guarded(callback, "MODIFY", () -> {
                    callback.modifyLegacyLootTable(key, builder, source);
                    return null;
                });
            }
        }

        @Override
        public void modifyLegacyLootTableById(Object resources, Object lootManager, Object id, Object builder,
                Object source) {
            for (LegacyLootModify callback : callbacks) {
                guarded(callback, "MODIFY", () -> {
                    callback.modifyLegacyLootTableById(resources, lootManager, id, builder, source);
                    return null;
                });
            }
        }
    }

    /** The first callback that returns a table wins, as in old Fabric API. */
    private static final class ReplaceInvoker implements LegacyLootReplace {
        private final LegacyLootReplace[] callbacks;

        ReplaceInvoker(LegacyLootReplace[] callbacks) {
            this.callbacks = callbacks;
        }

        @Override
        public Object replaceLegacyLootTable(Object key, Object table, Object source) {
            for (LegacyLootReplace callback : callbacks) {
                Object replaced = guarded(callback, "REPLACE", () -> callback.replaceLegacyLootTable(key, table, source));
                if (replaced != null) return replaced;
            }
            return null;
        }

        @Override
        public Object replaceLegacyLootTableById(Object resources, Object lootManager, Object id, Object table,
                Object source) {
            for (LegacyLootReplace callback : callbacks) {
                Object replaced = guarded(callback, "REPLACE",
                        () -> callback.replaceLegacyLootTableById(resources, lootManager, id, table, source));
                if (replaced != null) return replaced;
            }
            return null;
        }
    }

    private static final class LoadedInvoker implements LegacyLootLoaded {
        private final LegacyLootLoaded[] callbacks;

        LoadedInvoker(LegacyLootLoaded[] callbacks) {
            this.callbacks = callbacks;
        }

        @Override
        public void onLegacyLootTablesLoaded(Object resources, Object registry) {
            for (LegacyLootLoaded callback : callbacks) {
                guarded(callback, "ALL_LOADED", () -> {
                    callback.onLegacyLootTablesLoaded(resources, registry);
                    return null;
                });
            }
        }

        @Override
        public void onLegacyLootTablesLoadedWithManager(Object resources, Object lootManager) {
            for (LegacyLootLoaded callback : callbacks) {
                guarded(callback, "ALL_LOADED", () -> {
                    callback.onLegacyLootTablesLoadedWithManager(resources, lootManager);
                    return null;
                });
            }
        }
    }

    private static final class LoadingInvoker implements LegacyLootTableLoadingCallback {
        private final LegacyLootTableLoadingCallback[] callbacks;

        LoadingInvoker(LegacyLootTableLoadingCallback[] callbacks) {
            this.callbacks = callbacks;
        }

        @Override
        public void onLegacyLootTableLoading(Object resources, Object lootManager, Object id, Object builder,
                Object setter) {
            for (LegacyLootTableLoadingCallback callback : callbacks) {
                guarded(callback, "LootTableLoadingCallback", () -> {
                    callback.onLegacyLootTableLoading(resources, lootManager, id, builder, setter);
                    return null;
                });
            }
        }
    }

    private static Object guarded(Object callback, String event, Supplier<Object> call) {
        try {
            return call.get();
        } catch (LinkageError | RuntimeException e) {
            warnOnce(event + ":" + callback.getClass().getName(), "The old loot table " + event + " callback "
                    + callback.getClass().getName() + " failed, so its loot changes are skipped and the server goes "
                    + "on loading its data packs: " + e);
            return null;
        }
    }

    // ---- The host's events --------------------------------------------------------------------

    /** Registers one listener on a host v3 event; a host without the loot API keeps old callbacks but never runs them. */
    @SuppressWarnings("unchecked")
    private static void listenOnHost(Member hostEvent, String listenerType, String method, String label,
            Function<Object[], Object> body) {
        Optional<MethodHandle> read = HostLink.handle(hostEvent);
        Optional<Class<?>> type = HostLink.type(listenerType);
        if (read.isEmpty() || type.isEmpty()) {
            warnOnce("no-loot-api", "This game has no Fabric API loot events, so old loot table callbacks are kept "
                    + "but never run. Install Fabric API to use them.");
            return;
        }
        InvocationHandler handler = (proxy, invoked, args) -> {
            if (invoked.getName().equals(method)) return body.apply(args);
            return objectMethodOrDefault(proxy, invoked, args, label);
        };
        Object listener = Proxy.newProxyInstance(type.get().getClassLoader(), new Class<?>[]{type.get()}, handler);
        ((Event<Object>) call(read.get())).register(listener);
    }

    private static Object objectMethodOrDefault(Object proxy, Method method, Object[] args, String label)
            throws Throwable {
        boolean noArgs = method.getParameterCount() == 0;
        if (method.getName().equals("equals") && method.getParameterCount() == 1) return proxy == args[0];
        if (method.getName().equals("hashCode") && noArgs) return System.identityHashCode(proxy);
        if (method.getName().equals("toString") && noArgs) return label;
        if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
        throw new UnsupportedOperationException(label + " has no answer for " + method.getName());
    }

    // ---- Shapes ------------------------------------------------------------------------------

    /** ERASED_* overrides a shared erased method (a retyped lambda); TYPED_* keeps the method a class was written with. */
    private enum Kind { ERASED_KEY, ERASED_ID, TYPED_KEY, TYPED_ID, NONE }

    private static final String REGISTRY = "net.minecraft.core.Registry";

    private record Shape(Kind kind, MethodHandle handle) {}

    /** Finds once per class how a callback implements its old type; {@code keyArity} is -1 for a one-shape type. */
    private static ClassValue<Shape> shapes(Class<?> shared, String keyName, int keyArity, String idName, int idArity,
            String typedName) {
        return new ClassValue<>() {
            @Override
            protected Shape computeValue(Class<?> type) {
                if (keyArity >= 0 && overrides(type, shared, keyName, keyArity)) return new Shape(Kind.ERASED_KEY, null);
                if (idName != null && overrides(type, shared, idName, idArity)) return new Shape(Kind.ERASED_ID, null);
                try {
                    for (Method method : type.getMethods()) {
                        if (!method.getName().equals(typedName) || Modifier.isAbstract(method.getModifiers())
                                || method.isBridge()) {
                            continue;
                        }
                        int count = method.getParameterCount();
                        // The two loaded shapes have one count; the newer one's second argument is the registry.
                        boolean newer = count == keyArity && (keyArity != idArity
                                || method.getParameterTypes()[count - 1].getName().equals(REGISTRY));
                        if (newer) return typed(method, Kind.TYPED_KEY);
                        if (count == idArity) return typed(method, Kind.TYPED_ID);
                    }
                } catch (LinkageError e) {
                    // Reading the methods loads their parameter types, which may be gone on this host.
                    warnOnce("loot-shape:" + type.getName(), "The old loot callback " + type.getName()
                            + " names a type this game lacks (" + e + "), so it is skipped.");
                }
                return new Shape(Kind.NONE, null);
            }
        };
    }

    private static final ClassValue<Shape> MODIFY_SHAPES = shapes(LegacyLootModify.class, "modifyLegacyLootTable", 3,
            "modifyLegacyLootTableById", 5, "modifyLootTable");
    private static final ClassValue<Shape> REPLACE_SHAPES = shapes(LegacyLootReplace.class, "replaceLegacyLootTable",
            3, "replaceLegacyLootTableById", 5, "replaceLootTable");
    // Both loaded shapes take two arguments; a class keeps the newer one, whose second argument is the registry.
    private static final ClassValue<Shape> LOADED_SHAPES = shapes(LegacyLootLoaded.class, "onLegacyLootTablesLoaded",
            2, "onLegacyLootTablesLoadedWithManager", 2, "onLootTablesLoaded");
    private static final ClassValue<Shape> LOADING_SHAPES = shapes(LegacyLootTableLoadingCallback.class, null, -1,
            null, 5, "onLootTableLoading");

    private static boolean overrides(Class<?> type, Class<?> shared, String name, int arity) {
        Class<?>[] params = new Class<?>[arity];
        Arrays.fill(params, Object.class);
        try {
            return type.getMethod(name, params).getDeclaringClass() != shared;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    private static Shape typed(Method method, Kind kind) {
        try {
            // A mod's package-private class is not public; its method is.
            method.setAccessible(true);
            MethodHandle handle = MethodHandles.lookup().unreflect(method)
                    .asType(MethodType.genericMethodType(method.getParameterCount() + 1));
            return new Shape(kind, handle);
        } catch (IllegalAccessException | RuntimeException e) {
            warnOnce("loot-access:" + method.getDeclaringClass().getName(), "The old loot callback "
                    + method.getDeclaringClass().getName() + " cannot be called from Retromod (" + e + "), so it is skipped.");
            return new Shape(Kind.NONE, null);
        }
    }

    private static Object invoke(MethodHandle handle, Object callback, Object... args) {
        Object[] all = new Object[args.length + 1];
        all[0] = callback;
        System.arraycopy(args, 0, all, 1, args.length);
        return call(handle, all);
    }

    private static void unserved(Object callback, String method) {
        warnOnce("loot-unserved:" + callback.getClass().getName(), "The old loot callback "
                + callback.getClass().getName() + " has no " + method + " method Retromod recognizes, so it is skipped.");
    }

    // ---- Plumbing ----------------------------------------------------------------------------

    private static Object call(MethodHandle handle, Object... args) {
        try {
            // Fixed arity, so an array argument is passed as it is.
            return handle.asFixedArity().invokeWithArguments(args);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("A host call failed: " + handle, e);
        }
    }

    private static void warnOnce(String key, String message) {
        if (REPORTED.add(key)) LOGGER.warn(message);
    }
}
