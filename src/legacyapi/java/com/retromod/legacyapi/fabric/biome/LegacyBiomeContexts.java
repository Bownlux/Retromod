/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.biome;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.biome.v1.BiomeModificationContext;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.Music;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.attribute.AmbientAdditionsSettings;
import net.minecraft.world.attribute.AmbientMoodSettings;
import net.minecraft.world.attribute.AmbientParticle;
import net.minecraft.world.attribute.AmbientSounds;
import net.minecraft.world.attribute.BackgroundMusic;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.Biome;

/** Old biome effect and weather setters, which 26.x keeps as biome environment attributes. */
public final class LegacyBiomeContexts {

    // The sound parts old calls set on one biome, kept until they make one AmbientSounds value.
    private static final Map<Object, Sounds> SOUNDS = Collections.synchronizedMap(new WeakHashMap<>());
    private static boolean unreachedLogged;

    private LegacyBiomeContexts() {}

    /** {@code setAmbientSound(Optional)}, holding a sound event or a holder of one. */
    public static void ambientSound(BiomeModificationContext.EffectsContext effects, Optional<?> sound) {
        sounds(effects, parts -> parts.loop = sound.map(LegacyBiomeContexts::soundHolder));
    }

    /** {@code setAmbientSound(Holder)}. */
    public static void ambientSound(BiomeModificationContext.EffectsContext effects, Holder<SoundEvent> sound) {
        sounds(effects, parts -> parts.loop = Optional.of(sound));
    }

    /** {@code setAmbientSound(SoundEvent)}, the 1.16 and 1.18 form. */
    public static void ambientSound(BiomeModificationContext.EffectsContext effects, SoundEvent sound) {
        sounds(effects, parts -> parts.loop = Optional.of(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound)));
    }

    public static void clearAmbientSound(BiomeModificationContext.EffectsContext effects) {
        sounds(effects, parts -> parts.loop = Optional.empty());
    }

    @SuppressWarnings("unchecked")
    public static void moodSound(BiomeModificationContext.EffectsContext effects, Optional<?> mood) {
        sounds(effects, parts -> parts.mood = (Optional<AmbientMoodSettings>) mood);
    }

    public static void moodSound(BiomeModificationContext.EffectsContext effects, AmbientMoodSettings mood) {
        sounds(effects, parts -> parts.mood = Optional.ofNullable(mood));
    }

    public static void clearMoodSound(BiomeModificationContext.EffectsContext effects) {
        sounds(effects, parts -> parts.mood = Optional.empty());
    }

    /** {@code setAdditionsSound(Optional)}: an old biome had one additions sound, which becomes the whole list. */
    public static void additionsSound(BiomeModificationContext.EffectsContext effects, Optional<?> additions) {
        sounds(effects, parts -> parts.additions = additions.map(value -> List.of((AmbientAdditionsSettings) value))
                .orElse(List.of()));
    }

    public static void additionsSound(BiomeModificationContext.EffectsContext effects, AmbientAdditionsSettings additions) {
        sounds(effects, parts -> parts.additions = additions == null ? List.of() : List.of(additions));
    }

    public static void clearAdditionsSound(BiomeModificationContext.EffectsContext effects) {
        sounds(effects, parts -> parts.additions = List.of());
    }

    /** {@code setMusic(Optional)}, holding a track or a 1.21.5 weighted list of them. */
    public static void music(BiomeModificationContext.EffectsContext effects, Optional<?> music) {
        Optional<Music> track = music.flatMap(LegacyBiomeContexts::track);
        Biome biome = biome(effects);
        BackgroundMusic base = current(biome, EnvironmentAttributes.BACKGROUND_MUSIC, BackgroundMusic.OVERWORLD);
        // An empty old value played the default game music.
        Optional<Music> played = track.isPresent() ? track : BackgroundMusic.OVERWORLD.defaultMusic();
        // The old biome track replaced only the default game music, so creative and underwater music stay as they were.
        set(effects, EnvironmentAttributes.BACKGROUND_MUSIC,
                new BackgroundMusic(played, base.creativeMusic(), base.underwaterMusic()));
    }

    public static void music(BiomeModificationContext.EffectsContext effects, Music music) {
        music(effects, Optional.ofNullable(music));
    }

    /** {@code setMusic(WeightedList)}: 26.x plays one track per biome, so the first one is kept. */
    public static void music(BiomeModificationContext.EffectsContext effects, WeightedList<?> music) {
        music(effects, Optional.ofNullable(music));
    }

    public static void clearMusic(BiomeModificationContext.EffectsContext effects) {
        music(effects, Optional.empty());
    }

    /** {@code setParticleConfig(Optional)}: an old biome had one ambient particle, which becomes the whole list. */
    public static void particles(BiomeModificationContext.EffectsContext effects, Optional<?> particle) {
        set(effects, EnvironmentAttributes.AMBIENT_PARTICLES,
                particle.map(value -> List.of((AmbientParticle) value)).orElse(List.of()));
    }

    public static void particles(BiomeModificationContext.EffectsContext effects, AmbientParticle particle) {
        particles(effects, Optional.ofNullable(particle));
    }

    public static void clearParticles(BiomeModificationContext.EffectsContext effects) {
        particles(effects, Optional.empty());
    }

    /** {@code WeatherContext.setPrecipitation(Precipitation)}: 1.19.4 kept only whether it rains or snows at all. */
    public static void precipitation(BiomeModificationContext.WeatherContext weather, Biome.Precipitation precipitation) {
        weather.setPrecipitation(precipitation != null && precipitation != Biome.Precipitation.NONE);
    }

    /** The ambient sound parts set so far on this biome, starting from what the biome had. */
    private static void sounds(BiomeModificationContext.EffectsContext effects, java.util.function.Consumer<Sounds> change) {
        Sounds parts;
        synchronized (SOUNDS) {
            parts = SOUNDS.computeIfAbsent(effects, key -> new Sounds(
                    current(biome(effects), EnvironmentAttributes.AMBIENT_SOUNDS, AmbientSounds.EMPTY)));
        }
        change.accept(parts);
        set(effects, EnvironmentAttributes.AMBIENT_SOUNDS, new AmbientSounds(parts.loop, parts.mood, parts.additions));
    }

    @SuppressWarnings("unchecked")
    private static Holder<SoundEvent> soundHolder(Object sound) {
        if (sound instanceof Holder<?> holder) return (Holder<SoundEvent>) holder;
        return BuiltInRegistries.SOUND_EVENT.wrapAsHolder((SoundEvent) sound);
    }

    private static Optional<Music> track(Object value) {
        if (value instanceof Music music) return Optional.of(music);
        if (value instanceof WeightedList<?> list && !list.unwrap().isEmpty()) {
            Weighted<?> first = list.unwrap().get(0);
            if (first.value() instanceof Music music) return Optional.of(music);
        }
        return Optional.empty();
    }

    /** Sets an attribute on the biome the effects context edits, through the context's attribute context. */
    private static <T> void set(BiomeModificationContext.EffectsContext effects, EnvironmentAttribute<T> attribute, T value) {
        BiomeModificationContext context = owner(effects);
        if (context == null) {
            logUnreached(effects);
            return;
        }
        context.getAttributes().set(attribute, value);
    }

    /** The biome's own value of {@code attribute} before this modification, or {@code fallback} when it sets none. */
    private static <T> T current(Biome biome, EnvironmentAttribute<T> attribute, T fallback) {
        if (biome == null || !biome.getAttributes().contains(attribute)) return fallback;
        return biome.getAttributes().applyModifier(attribute, fallback);
    }

    /** The modification context an inner context belongs to; Fabric API keeps it as the inner class's outer instance. */
    private static BiomeModificationContext owner(Object inner) {
        Object found = fieldOfType(inner, BiomeModificationContext.class);
        return found instanceof BiomeModificationContext context ? context : null;
    }

    private static Biome biome(BiomeModificationContext.EffectsContext effects) {
        BiomeModificationContext context = owner(effects);
        Object found = context == null ? null : fieldOfType(context, Biome.class);
        return found instanceof Biome biome ? biome : null;
    }

    private static Object fieldOfType(Object holder, Class<?> type) {
        for (Class<?> owner = holder.getClass(); owner != null && owner != Object.class; owner = owner.getSuperclass()) {
            for (Field field : owner.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || !type.isAssignableFrom(field.getType())) continue;
                try {
                    field.setAccessible(true);
                    return field.get(holder);
                } catch (ReflectiveOperationException | RuntimeException unreadable) {
                    return null;
                }
            }
        }
        return null;
    }

    private static synchronized void logUnreached(Object effects) {
        if (unreachedLogged) return;
        unreachedLogged = true;
        LegacyLog.warn("Retromod could not reach the biome behind " + effects.getClass().getName()
                + ", so old biome sound, music and particle settings are skipped.");
    }

    /** One biome's ambient sound parts. */
    private static final class Sounds {
        Optional<Holder<SoundEvent>> loop;
        Optional<AmbientMoodSettings> mood;
        List<AmbientAdditionsSettings> additions;

        Sounds(AmbientSounds base) {
            loop = base.loop();
            mood = base.mood();
            additions = base.additions();
        }
    }
}
