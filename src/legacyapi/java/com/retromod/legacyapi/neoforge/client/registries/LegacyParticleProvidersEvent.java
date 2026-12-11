/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.registries;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleResources;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;

/** NeoForge 26.3's particle provider event, posted while NeoForge 26.4 fills the particle provider registry. */
public class LegacyParticleProvidersEvent extends LegacyRegistryEvent {

    // NeoForge adds this factory to ParticleResources; the vanilla jar lacks it, so it is looked up by name.
    private static final String SPRITE_FACTORY = "instantiateSpriteParticleRegistration";
    private static volatile Method spriteFactory;

    LegacyParticleProvidersEvent() {}

    /** {@code registerSpecial(type, provider)}: a provider that makes the type's particles without a sprite set. */
    public <T extends ParticleOptions> void registerSpecial(ParticleType<T> type, ParticleProvider<T> provider) {
        addByType(ClientRegistries.PARTICLE_PROVIDER, BuiltInRegistries.PARTICLE_TYPE, type, provider);
    }

    /** {@code registerSpriteSet(type, registration)}: a provider built on the sprites the type's particle file names. */
    public <T extends ParticleOptions> void registerSpriteSet(ParticleType<T> type,
            ParticleResources.SpriteParticleRegistration<T> registration) {
        ParticleProvider<?> provider = spriteProvider(type, registration);
        if (provider != null) addByType(ClientRegistries.PARTICLE_PROVIDER, BuiltInRegistries.PARTICLE_TYPE, type, provider);
    }

    // NeoForge's own particle register builds a sprite set provider with this factory, which keeps the set it fills.
    private static ParticleProvider<?> spriteProvider(ParticleType<?> type, Object registration) {
        try {
            Method factory = spriteFactory;
            if (factory == null) {
                factory = ParticleResources.class.getMethod(SPRITE_FACTORY, ParticleType.class,
                        ParticleResources.SpriteParticleRegistration.class);
                spriteFactory = factory;
            }
            return (ParticleProvider<?>) factory.invoke(null, type, registration);
        } catch (InvocationTargetException failed) {
            LegacyLog.warn("An old particle provider for " + type + " failed while it was built, so its particles are left"
                    + " out: " + failed.getCause());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError missing) {
            LegacyLog.warnOnce("neoforge sprite particle factory", "Retromod could not reach NeoForge's sprite particle"
                    + " factory, so old particles that use sprite sets are left out: " + missing);
        }
        return null;
    }
}
