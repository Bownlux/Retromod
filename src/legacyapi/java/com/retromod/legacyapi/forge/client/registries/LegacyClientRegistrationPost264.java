/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.forge.client.registries;

import com.retromod.shim.common.embedded.LegacyLog;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraftforge.eventbus.api.bus.BusGroup;
import net.minecraftforge.eventbus.api.bus.EventBus;
import net.minecraftforge.eventbus.api.event.MutableEvent;
import net.minecraftforge.fml.ActiveModContainer;
import net.minecraftforge.registries.RegisterEvent;

/** Posts this copy's old renderer and particle events while Forge 26.4 fills the client registries that replaced them. */
final class LegacyClientRegistrationPost264 {

    private static boolean listening;
    private static LegacyRenderersEvent264 renderers;
    private static LegacyParticleProvidersEvent264 particles;

    private LegacyClientRegistrationPost264() {}

    /** Listens on the constructing mod's bus group the first time this copy installs. */
    static void listen() {
        // Construction is the only time FML names an active mod; a container without a group is no Java mod.
        BusGroup group = ActiveModContainer.get().getModBusGroup();
        if (group == null) return;
        synchronized (LegacyClientRegistrationPost264.class) {
            if (listening) return;
            listening = true;
        }
        // Forge posts one register event per registry, the client registries after the game's, once every mod constructed.
        RegisterEvent.getBus(group).addListener(LegacyClientRegistrationPost264::onRegister);
    }

    private static void onRegister(RegisterEvent event) {
        ResourceKey<?> registry = event.getRegistryKey();
        if (ClientRegistries.ENTITY_RENDERER.equals(registry) || ClientRegistries.BLOCK_ENTITY_RENDERER.equals(registry)) {
            renderers().entries.registerInto(event);
        } else if (ClientRegistries.PARTICLE_PROVIDER.equals(registry)) {
            particles().registerInto(event);
        }
    }

    // Each event is posted the first time one of its registries fills, and each registry then takes its own part.
    private static synchronized LegacyRenderersEvent264 renderers() {
        if (renderers == null) {
            renderers = new LegacyRenderersEvent264();
            post(LegacyRenderersEvent264.BUS, renderers);
        }
        return renderers;
    }

    private static synchronized LegacyParticleProvidersEvent264 particles() {
        if (particles == null) {
            particles = new LegacyParticleProvidersEvent264();
            post(LegacyParticleProvidersEvent264.BUS, particles);
        }
        return particles;
    }

    // This runs while the client starts, where a throw would stop the game.
    private static <E extends MutableEvent> void post(EventBus<E> bus, E event) {
        try {
            bus.post(event);
        } catch (RuntimeException | LinkageError failure) {
            LegacyLog.warn("An old " + event.getClass().getSimpleName() + " listener threw; Retromod kept what the"
                    + " listeners before it registered: " + failure);
        }
    }
}
