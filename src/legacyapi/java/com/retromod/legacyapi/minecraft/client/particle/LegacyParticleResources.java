/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.particle;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleResources;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.AbstractMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** 26.3's ParticleResources calls on 26.4, which builds its provider lookup once and keeps sprite sets in a static map by key. */
public final class LegacyParticleResources {

    private static Field providersField;
    private static Field spriteSetsField;
    private static Constructor<?> spriteSetConstructor;
    private static Method createMethod;

    private LegacyParticleResources() {}

    /** 26.3's {@code resources.register(type, provider)}: the live lookup the particle engine reads gets the provider. */
    public static void register(ParticleResources resources, ParticleType<?> type, ParticleProvider<?> provider) {
        providers(resources).put(type, provider);
    }

    /** 26.3's {@code resources.register(type, registration)}: a sprite set the next reload fills, and a provider made from it. */
    public static void register(ParticleResources resources, ParticleType<?> type, Object registration) {
        SpriteSet sprites = (SpriteSet) newSpriteSet();
        spriteSets().put(providerKey(BuiltInRegistries.PARTICLE_TYPE.getKey(type)), sprites);
        providers(resources).put(type, create(registration, sprites));
    }

    /** 26.3's {@code spriteSets} field: the sprite sets by particle id, over 26.4's map by provider key. */
    public static Map<Identifier, Object> spriteSets(ParticleResources resources) {
        return new SpriteSetsById(spriteSets());
    }

    /** 26.3's {@code getProviders()}, by particle type id; reads, puts and removals reach 26.4's lookup, iteration does not. */
    public static Int2ObjectMap<ParticleProvider<?>> getProviders(ParticleResources resources) {
        return new ProvidersById(providers(resources));
    }

    // The provider key 26.4 files a particle type's sprite set under.
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static ResourceKey<Object> providerKey(Identifier id) {
        return ResourceKey.create((ResourceKey) ClientRegistries.PARTICLE_PROVIDER, id);
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, ParticleProvider<?>> providers(ParticleResources resources) {
        try {
            if (providersField == null) providersField = accessible(ParticleResources.class.getDeclaredField("providers"));
            return (Map<Object, ParticleProvider<?>>) providersField.get(resources);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Retromod could not reach the particle providers of this Minecraft version", e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Object> spriteSets() {
        try {
            if (spriteSetsField == null) spriteSetsField = accessible(ParticleResources.class.getDeclaredField("SPRITE_SETS"));
            return (Map<Object, Object>) spriteSetsField.get(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Retromod could not reach the particle sprite sets of this Minecraft version", e);
        }
    }

    // ParticleResources.MutableSpriteSet, whose constructor 26.4 made private.
    private static Object newSpriteSet() {
        try {
            if (spriteSetConstructor == null) {
                Class<?> type = Class.forName(ParticleResources.class.getName() + "$MutableSpriteSet", false,
                        ParticleResources.class.getClassLoader());
                spriteSetConstructor = type.getDeclaredConstructor();
                spriteSetConstructor.setAccessible(true);
            }
            return spriteSetConstructor.newInstance();
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Retromod could not make a particle sprite set on this Minecraft version", e);
        }
    }

    // SpriteParticleRegistration.create, by reflection: the interface is package-private, so this class cannot name it.
    private static ParticleProvider<?> create(Object registration, SpriteSet sprites) {
        try {
            if (createMethod == null) {
                Class<?> type = Class.forName(ParticleResources.class.getName() + "$SpriteParticleRegistration", false,
                        ParticleResources.class.getClassLoader());
                Method create = type.getMethod("create", SpriteSet.class);
                create.setAccessible(true);
                createMethod = create;
            }
            return (ParticleProvider<?>) createMethod.invoke(registration, sprites);
        } catch (InvocationTargetException failure) {
            // The mod's own factory failed; its error goes on unchanged.
            if (failure.getCause() instanceof RuntimeException runtime) throw runtime;
            if (failure.getCause() instanceof Error error) throw error;
            throw new IllegalStateException(failure.getCause());
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("Retromod could not make a particle provider on this Minecraft version", e);
        }
    }

    private static Field accessible(Field field) {
        field.setAccessible(true);
        return field;
    }

    // The old map keyed by particle id over 26.4's keyed by provider key.
    private static final class SpriteSetsById extends AbstractMap<Identifier, Object> {

        private final Map<Object, Object> byKey;

        SpriteSetsById(Map<Object, Object> byKey) {
            this.byKey = byKey;
        }

        @Override
        public Object get(Object id) {
            return id instanceof Identifier identifier ? byKey.get(providerKey(identifier)) : null;
        }

        @Override
        public boolean containsKey(Object id) {
            return id instanceof Identifier identifier && byKey.containsKey(providerKey(identifier));
        }

        @Override
        public Object put(Identifier id, Object sprites) {
            return byKey.put(providerKey(id), sprites);
        }

        @Override
        public Object remove(Object id) {
            return id instanceof Identifier identifier ? byKey.remove(providerKey(identifier)) : null;
        }

        @Override
        public Set<Entry<Identifier, Object>> entrySet() {
            Set<Entry<Identifier, Object>> entries = new LinkedHashSet<>();
            for (Entry<Object, Object> entry : byKey.entrySet()) {
                entries.add(new SimpleImmutableEntry<>(((ResourceKey<?>) entry.getKey()).identifier(), entry.getValue()));
            }
            return entries;
        }
    }

    // The old map keyed by particle type id over 26.4's keyed by the type itself.
    private static final class ProvidersById extends Int2ObjectOpenHashMap<ParticleProvider<?>> {

        private final Map<Object, ParticleProvider<?>> byType;

        ProvidersById(Map<Object, ParticleProvider<?>> byType) {
            this.byType = byType;
        }

        @Override
        public ParticleProvider<?> get(int id) {
            ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.byId(id);
            return type == null ? null : byType.get(type);
        }

        @Override
        public boolean containsKey(int id) {
            ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.byId(id);
            return type != null && byType.containsKey(type);
        }

        @Override
        public ParticleProvider<?> put(int id, ParticleProvider<?> provider) {
            ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.byId(id);
            return type == null ? null : byType.put(type, provider);
        }

        @Override
        public ParticleProvider<?> remove(int id) {
            ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.byId(id);
            return type == null ? null : byType.remove(type);
        }
    }
}
