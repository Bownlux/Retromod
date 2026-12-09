/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.polyfill.minecraft;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/** Fabric API's old living and mob entity type builder calls, answered on the vanilla builder that took the old builder's place. */
public final class RetroFabricMobBuilder {

    // The build work each builder recorded, shared by every mod's copy of this class and RetroEntityTypeBuild.
    static final String PENDING_BUILD_SLOT = "retromod.entity-builder.pending-build";
    private static final String BUILDER = "net.minecraft.world.entity.EntityType$Builder";
    private static final int ATTRIBUTES = 0;
    private static final int PLACEMENT = 1;
    private static final int HEIGHTMAP = 2;
    private static final int PREDICATE = 3;
    private static final int CATEGORY = 4;
    private static final int FACTORY = 5;

    // What each builder asked for: the attribute supplier, the spawn placement, heightmap and predicate, the category and the factory.
    private static final Map<Object, Object[]> EXTRAS = Collections.synchronizedMap(new WeakHashMap<>());

    private RetroFabricMobBuilder() {}

    /** {@code spawnGroup(category)}: the vanilla builder takes its category when created, so the build uses a new one. */
    public static Object spawnGroup(Object builder, Object category) {
        if (builder != null && category != null) extras(builder)[CATEGORY] = category;
        return builder;
    }

    /** {@code entityFactory(factory)}, recorded like the category. */
    public static Object entityFactory(Object builder, Object factory) {
        if (builder != null && factory != null) extras(builder)[FACTORY] = factory;
        return builder;
    }

    /** {@code defaultAttributes(supplier)}: registered for the type once it is built. */
    public static Object defaultAttributes(Object builder, Supplier<?> attributes) {
        if (builder != null) extras(builder)[ATTRIBUTES] = attributes;
        return builder;
    }

    /** {@code spawnRestriction(placement, heightmap, predicate)}: registered for the type once it is built. */
    public static Object spawnRestriction(Object builder, Object placement, Object heightmap, Object predicate) {
        if (builder != null) {
            Object[] extras = extras(builder);
            extras[PLACEMENT] = placement;
            extras[HEIGHTMAP] = heightmap;
            extras[PREDICATE] = predicate;
        }
        return builder;
    }

    /** The extras recorded for this builder; the first call leaves the work its build runs. */
    private static Object[] extras(Object builder) {
        synchronized (EXTRAS) {
            Object[] extras = EXTRAS.get(builder);
            if (extras != null) return extras;
            Object[] created = new Object[6];
            EXTRAS.put(builder, created);
            Map<Object, Object> pending = pending();
            // The work takes the builder as an argument, so the weak map's value never holds its key.
            BiFunction<Object, Function<Object, Object>, Object> work = (from, build) -> build(from, created, build);
            synchronized (pending) {
                pending.put(builder, work);
            }
            return created;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Object> pending() {
        synchronized (System.getProperties()) {
            Object slot = System.getProperties().get(PENDING_BUILD_SLOT);
            if (slot instanceof Map<?, ?> map) return (Map<Object, Object>) map;
            // Weak, so a builder a mod never builds does not stay in memory.
            Map<Object, Object> created = Collections.synchronizedMap(new WeakHashMap<>());
            System.getProperties().put(PENDING_BUILD_SLOT, created);
            return created;
        }
    }

    /** Builds the type the old builder asked for, then registers its attributes and spawn placement. */
    private static Object build(Object builder, Object[] extras, Function<Object, Object> build) {
        Object type = build.apply(withCategoryAndFactory(builder, extras));
        register(type, extras);
        return type;
    }

    /** The builder to build from: this one, or a new vanilla builder with the recorded category and factory. */
    private static Object withCategoryAndFactory(Object builder, Object[] extras) {
        if (extras[CATEGORY] == null && extras[FACTORY] == null) return builder;
        try {
            Class<?> type = Class.forName(BUILDER, false, builder.getClass().getClassLoader());
            Object factory = extras[FACTORY] != null ? extras[FACTORY] : read(type, builder, "factory");
            Object category = extras[CATEGORY] != null ? extras[CATEGORY] : read(type, builder, "category");
            // Both fields are final, so a new builder takes them and every other setting is copied over.
            Object fresh = factoryMethod(type).invoke(null, factory, category);
            for (Field field : type.getDeclaredFields()) {
                int modifiers = field.getModifiers();
                if (Modifier.isStatic(modifiers) || Modifier.isFinal(modifiers)) continue;
                // This copies canSpawnFarFromPlayer too, which old Fabric API set from the category the builder was created with.
                field.setAccessible(true);
                field.set(fresh, field.get(builder));
            }
            return fresh;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            System.out.println("[Retromod] Could not give an old Fabric entity type builder its category and factory, so it"
                    + " keeps its defaults: " + cause);
            return builder;
        }
    }

    private static Object read(Class<?> type, Object builder, String name) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(builder);
    }

    /** The vanilla builder's {@code of(factory, category)}. */
    private static Method factoryMethod(Class<?> type) throws NoSuchMethodException {
        for (Method method : type.getMethods()) {
            if (method.getName().equals("of") && Modifier.isStatic(method.getModifiers()) && method.getParameterCount() == 2) {
                return method;
            }
        }
        throw new NoSuchMethodException(type.getName() + ".of(factory, category)");
    }

    /** Registers what an old builder asked for, the way Fabric API's own build did, once the type exists. */
    private static void register(Object type, Object[] extras) {
        if (type == null) return;
        if (extras[ATTRIBUTES] instanceof Supplier<?> attributes) registerAttributes(type, attributes.get());
        if (extras[PLACEMENT] != null) registerPlacement(type, extras);
    }

    /** {@code FabricDefaultAttributeRegistry.register(type, builder)}, the overload that takes the supplier's value. */
    private static void registerAttributes(Object type, Object builder) {
        try {
            Class<?> registry = Class.forName("net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry",
                    true, type.getClass().getClassLoader());
            for (Method method : registry.getMethods()) {
                if (method.getName().equals("register") && Modifier.isStatic(method.getModifiers())
                        && method.getParameterCount() == 2 && method.getParameterTypes()[1].isInstance(builder)) {
                    method.invoke(null, type, builder);
                    return;
                }
            }
            throw new NoSuchMethodException("FabricDefaultAttributeRegistry.register");
        } catch (ReflectiveOperationException | RuntimeException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            System.out.println("[Retromod] Could not register the default attributes of " + type + ": " + cause);
        }
    }

    /** {@code SpawnPlacements.register(type, placement, heightmap, predicate)}, which vanilla keeps private. */
    private static void registerPlacement(Object type, Object[] extras) {
        try {
            Class<?> placements = Class.forName("net.minecraft.world.entity.SpawnPlacements", true,
                    type.getClass().getClassLoader());
            for (Method method : placements.getDeclaredMethods()) {
                if (method.getName().equals("register") && method.getParameterCount() == 4) {
                    method.setAccessible(true);
                    method.invoke(null, type, extras[PLACEMENT], extras[HEIGHTMAP], extras[PREDICATE]);
                    return;
                }
            }
            throw new NoSuchMethodException("SpawnPlacements.register");
        } catch (ReflectiveOperationException | RuntimeException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            System.out.println("[Retromod] Could not register the spawn placement of " + type + ", so it uses the default: "
                    + cause);
        }
    }
}
