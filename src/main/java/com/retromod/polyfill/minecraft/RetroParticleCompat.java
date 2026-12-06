/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.polyfill.minecraft;

/** Old particle calls the 1.21.9 particle rework removed, reached reflectively in Mojang or Fabric intermediary names. */
public final class RetroParticleCompat {

    private RetroParticleCompat() {}

    private static volatile java.lang.reflect.Method spriteSetGet;
    // Particles are built on the render thread, but a random source may not be shared between threads.
    private static final ThreadLocal<Object> RANDOM = ThreadLocal.withInitial(RetroParticleCompat::newRandom);
    private static volatile Object[] itemsLayer;

    private static final java.util.Map<String, Object> RENDER_TYPES =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** A render type record standing in for a mod's own implementation of the old interface. */
    public static Object renderTypeFor(Object legacy) {
        // One record per toString(), so the engine's map lookups see a stable key.
        String name = legacy == null ? "retromod_legacy_render_type" : legacy.toString();
        return RENDER_TYPES.computeIfAbsent(name, RetroParticleCompat::newRenderType);
    }

    private static Object newRenderType(String name) {
        try {
            Class<?> type = firstClass("net.minecraft.client.particle.ParticleRenderType", "net.minecraft.class_3999");
            // The record takes its name, and from 26.2 also a short name; both get the old type's name.
            for (java.lang.reflect.Constructor<?> constructor : type.getConstructors()) {
                Class<?>[] parameters = constructor.getParameterTypes();
                if (parameters.length > 0 && java.util.Arrays.stream(parameters).allMatch(String.class::equals)) {
                    Object[] args = new Object[parameters.length];
                    java.util.Arrays.fill(args, name);
                    return constructor.newInstance(args);
                }
            }
            throw new NoSuchMethodException(type.getName() + "(String...)");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Retromod could not create the particle render type "
                    + name + " for an old mod: " + e, e);
        }
    }

    /** Replacement for {@code TextureSheetParticle.pickSprite(SpriteSet)} (receiver as arg 0): a random sprite from the set. */
    public static void pickSprite(Object particle, Object spriteSet) {
        try {
            if (particle == null || spriteSet == null) return;
            java.lang.reflect.Method get = spriteSetGet;
            if (get == null) {
                Class<?> randomType = firstClass("net.minecraft.util.RandomSource", "net.minecraft.class_5819");
                get = firstMethod(firstClass("net.minecraft.client.particle.SpriteSet", "net.minecraft.class_4002"),
                        randomType, "get", "method_18139");
                spriteSetGet = get;
            }
            Object sprite = get.invoke(spriteSet, RANDOM.get());
            if (sprite == null) return;
            // Store into the protected sprite field, walking up to its declaring class.
            for (Class<?> c = particle.getClass(); c != null; c = c.getSuperclass()) {
                for (String name : new String[]{"sprite", "field_62632"}) {
                    try {
                        java.lang.reflect.Field f = c.getDeclaredField(name);
                        f.setAccessible(true);
                        f.set(particle, sprite);
                        return;
                    } catch (NoSuchFieldException walkUp) {
                        // keep climbing
                    }
                }
            }
        } catch (Throwable t) {
            // A particle left without a sprite is invisible, which beats a crash while it is built.
        }
    }

    /** A random source for a call to the {@code createParticle} that 1.21.9 gave one; the old call had none. */
    public static Object randomSource() {
        return RANDOM.get();
    }

    private static Object newRandom() {
        try {
            Class<?> randomType = firstClass("net.minecraft.util.RandomSource", "net.minecraft.class_5819");
            return firstMethod(randomType, null, "create", "method_43047").invoke(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Retromod could not create a random source for an old particle call: " + e, e);
        }
    }

    /** {@code Particle.setColor(red, green, blue)} from 1.21.8 and older, which 1.21.9 moved to quad particles. */
    public static void setColor(Object particle, float red, float green, float blue) {
        java.lang.reflect.Method setter = particle == null ? null : SETTERS.get(particle.getClass())[0];
        // A particle with no such setter draws nothing on these hosts, so its color has nowhere to go.
        if (setter != null) invoke(setter, particle, red, green, blue);
    }

    /** {@code Particle.setAlpha(alpha)} from 1.21.8 and older, which moved with the color. */
    public static void setAlpha(Object particle, float alpha) {
        java.lang.reflect.Method setter = particle == null ? null : SETTERS.get(particle.getClass())[1];
        if (setter != null) invoke(setter, particle, alpha);
    }

    // Each particle class's color and alpha setters: SingleQuadParticle's, its own override, or the ones Retromod gave
    // a direct Particle subclass. The ids 1.21.9 gave them on Fabric's intermediary hosts come first, since no Mojang
    // host has them and an intermediary host may hold a mod's own method under the Mojang name.
    private static final ClassValue<java.lang.reflect.Method[]> SETTERS = new ClassValue<>() {
        @Override
        protected java.lang.reflect.Method[] computeValue(Class<?> type) {
            Class<?>[] color = {float.class, float.class, float.class};
            return new java.lang.reflect.Method[]{declared(type, color, "method_74305", "setColor"),
                    declared(type, new Class<?>[]{float.class}, "method_74308", "setAlpha")};
        }
    };

    private static java.lang.reflect.Method declared(Class<?> type, Class<?>[] parameters, String... names) {
        for (String name : names) {
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                try {
                    java.lang.reflect.Method method = c.getDeclaredMethod(name, parameters);
                    method.setAccessible(true);
                    return method;
                } catch (NoSuchMethodException walkUp) {
                    // keep climbing
                } catch (RuntimeException inaccessible) {
                    return null;
                }
            }
        }
        return null;
    }

    private static void invoke(java.lang.reflect.Method method, Object target, Object... args) {
        try {
            method.invoke(target, args);
        } catch (java.lang.reflect.InvocationTargetException failed) {
            // The setter's own failure reaches the mod as a direct call would have.
            if (failed.getCause() instanceof RuntimeException runtime) throw runtime;
            if (failed.getCause() instanceof Error error) throw error;
            throw new IllegalStateException(failed.getCause());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The terrain layer, or the items layer when 1.21.11 and newer put the sprite on the items atlas. */
    public static Object atlasLayer(Object sprite, Object terrain) {
        if (sprite == null || terrain == null) return terrain;
        Object[] shape = itemsLayer;
        if (shape == null || shape[0] != terrain.getClass()) {
            shape = itemsLayerShape(sprite.getClass(), terrain);
            itemsLayer = shape;
        }
        if (shape.length == 1) return terrain;
        try {
            Object atlas = ((java.lang.reflect.Method) shape[2]).invoke(sprite);
            return shape[3].equals(atlas) ? shape[1] : terrain;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return terrain;
        }
    }

    /** The layer class, then the items layer, the sprite's atlas accessor and the items atlas id when the host has that layer. */
    private static Object[] itemsLayerShape(Class<?> spriteType, Object terrain) {
        Class<?> layerType = terrain.getClass();
        Object[] none = {layerType};
        try {
            // Found by shape, so Mojang and intermediary names both work: the layer is a record of a translucent flag,
            // an atlas id and a pipeline, and the sprite's one public accessor of that id type is its atlas.
            java.lang.reflect.RecordComponent[] components = layerType.getRecordComponents();
            if (components == null) return none;
            java.lang.reflect.RecordComponent atlasComponent = null;
            java.lang.reflect.Method spriteAtlas = null;
            for (java.lang.reflect.RecordComponent component : components) {
                for (java.lang.reflect.Method method : spriteType.getMethods()) {
                    if (method.getParameterCount() == 0 && !java.lang.reflect.Modifier.isStatic(method.getModifiers())
                            && method.getReturnType() == component.getType() && !component.getType().isPrimitive()) {
                        if (spriteAtlas != null) return none;
                        spriteAtlas = method;
                        atlasComponent = component;
                    }
                }
            }
            if (spriteAtlas == null) return none;
            Object terrainAtlas = atlasComponent.getAccessor().invoke(terrain);
            // The items layer is the one other layer of the terrain's translucency whose atlas no other layer shares.
            for (java.lang.reflect.Field field : layerType.getFields()) {
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers()) || field.getType() != layerType) continue;
                Object layer = field.get(null);
                Object atlas = atlasComponent.getAccessor().invoke(layer);
                if (layer != terrain && !atlas.equals(terrainAtlas) && sameTranslucency(layerType, layer, terrain)
                        && countLayersWithAtlas(layerType, atlasComponent, atlas) == 1) {
                    return new Object[]{layerType, layer, spriteAtlas, atlas};
                }
            }
            return none;
        } catch (ReflectiveOperationException | RuntimeException unreadable) {
            return none;
        }
    }

    private static boolean sameTranslucency(Class<?> layerType, Object a, Object b) throws ReflectiveOperationException {
        for (java.lang.reflect.RecordComponent component : layerType.getRecordComponents()) {
            if (component.getType() == boolean.class) {
                return component.getAccessor().invoke(a).equals(component.getAccessor().invoke(b));
            }
        }
        return false;
    }

    private static int countLayersWithAtlas(Class<?> layerType, java.lang.reflect.RecordComponent atlasComponent, Object atlas)
            throws ReflectiveOperationException {
        int count = 0;
        for (java.lang.reflect.Field field : layerType.getFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers()) && field.getType() == layerType
                    && atlas.equals(atlasComponent.getAccessor().invoke(field.get(null)))) {
                count++;
            }
        }
        return count;
    }

    private static Class<?> firstClass(String mojang, String intermediary) throws ClassNotFoundException {
        ClassLoader loader = RetroParticleCompat.class.getClassLoader();
        try {
            return Class.forName(mojang, false, loader);
        } catch (ClassNotFoundException intermediaryHost) {
            return Class.forName(intermediary, false, loader);
        }
    }

    /** The public method under the first of its names the host has; a null parameter means none. */
    private static java.lang.reflect.Method firstMethod(Class<?> type, Class<?> parameter, String... names)
            throws NoSuchMethodException {
        for (String name : names) {
            try {
                return parameter == null ? type.getMethod(name) : type.getMethod(name, parameter);
            } catch (NoSuchMethodException next) {
                // try the next naming
            }
        }
        throw new NoSuchMethodException(type.getName() + "." + names[0]);
    }
}
