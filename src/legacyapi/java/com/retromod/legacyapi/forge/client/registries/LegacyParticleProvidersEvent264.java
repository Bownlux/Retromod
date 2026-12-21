/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.forge.client.registries;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleResources;
import net.minecraft.core.WritableRegistry;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraftforge.eventbus.api.bus.EventBus;
import net.minecraftforge.eventbus.api.event.MutableEvent;
import net.minecraftforge.registries.RegisterEvent;

/** Forge 26.3's {@code RegisterParticleProvidersEvent} on Forge 26.4, whose providers go into the particle provider registry. */
public final class LegacyParticleProvidersEvent264 extends MutableEvent {

    /** The bus old listeners join, as they joined the old event's own bus. */
    public static final EventBus<LegacyParticleProvidersEvent264> BUS = EventBus.create(LegacyParticleProvidersEvent264.class);

    /** A sprite set provider waiting for the registry: the particle type and the factory that takes its sprites. */
    private record SpriteSetEntry(ParticleType<?> type, ParticleResources.SpriteParticleRegistration<?> registration) {}

    // 26.4 ties a sprite set to its particle file only in this private registration, so it is called by name.
    private static volatile Method spriteRegister;

    final LegacyClientEntries264 entries = new LegacyClientEntries264("RegisterParticleProvidersEvent");
    private final List<SpriteSetEntry> spriteSets = new ArrayList<>();

    LegacyParticleProvidersEvent264() {}

    /** {@code registerSpecial(type, provider)}: a provider that makes the type's particles without a sprite set. */
    public <T extends ParticleOptions> void registerSpecial(ParticleType<T> type, ParticleProvider<T> provider) {
        entries.addByType(ClientRegistries.PARTICLE_PROVIDER, BuiltInRegistries.PARTICLE_TYPE, type, provider);
    }

    /** {@code registerSpriteSet(type, registration)}: a provider built on the sprites the type's particle file names. */
    public <T extends ParticleOptions> void registerSpriteSet(ParticleType<T> type,
            ParticleResources.SpriteParticleRegistration<T> registration) {
        synchronized (spriteSets) {
            spriteSets.add(new SpriteSetEntry(type, registration));
        }
    }

    /** Adds the waiting providers to the particle provider registry {@code event} fills. */
    void registerInto(RegisterEvent event) {
        entries.registerInto(event);
        List<SpriteSetEntry> waiting;
        synchronized (spriteSets) {
            waiting = new ArrayList<>(spriteSets);
            spriteSets.clear();
        }
        if (waiting.isEmpty()) return;
        Method register = spriteRegister();
        if (register == null) return;
        // The event's registry is the one 26.4's own particles went into, still open while the event runs.
        Object registry = event.getVanillaRegistry();
        for (SpriteSetEntry entry : waiting) {
            try {
                register.invoke(null, registry, entry.type(), entry.registration());
            } catch (InvocationTargetException failed) {
                LegacyLog.warn("Retromod could not add the old sprite particle provider for " + entry.type()
                        + ", so its particles are left out: " + failed.getCause());
            } catch (ReflectiveOperationException | RuntimeException refused) {
                LegacyLog.warn("Retromod could not add the old sprite particle provider for " + entry.type()
                        + ", so its particles are left out: " + refused);
            }
        }
    }

    // ParticleResources.register(registry, type, registration), the private method 26.4's own sprite particles use.
    private static Method spriteRegister() {
        Method found = spriteRegister;
        if (found != null) return found;
        try {
            found = ParticleResources.class.getDeclaredMethod("register", WritableRegistry.class, ParticleType.class,
                    ParticleResources.SpriteParticleRegistration.class);
            found.setAccessible(true);
            spriteRegister = found;
            return found;
        } catch (ReflectiveOperationException | RuntimeException missing) {
            LegacyLog.warnOnce("forge sprite particle register", "Retromod could not reach Minecraft's sprite particle"
                    + " registration, so old particles that use sprite sets are left out: " + missing);
            return null;
        }
    }
}
