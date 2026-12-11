/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge;

import net.minecraft.client.renderer.entity.NoopRenderer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.LoggerFactory;

/** The particle, renderer and menu screen events, which NeoForge 26.4 replaced with client registries. Client only. */
final class ClientRegistrationEventsCase {

    private static final String CASE = "The old particle, renderer and menu screen events reach a method reference and @SubscribeEvent"
            + " methods, and an entity renderer registers through the renderer event (client start)";

    private static volatile boolean particles;
    private static volatile boolean menuScreens;
    private static volatile String renderers;
    private static boolean reported;

    private ClientRegistrationEventsCase() {}

    static void register(IEventBus modBus) {
        try {
            // Architectury's shape: a method reference whose parameter is the old event.
            modBus.addListener(ClientRegistrationEventsCase::onRenderers);
            // Sophisticated Core's shape: a class of @SubscribeEvent methods.
            modBus.register(Listeners.class);
            NeoForge.EVENT_BUS.addListener(ClientRegistrationEventsCase::onClientTick);
        } catch (Throwable t) {
            log("fail: " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void onRenderers(EntityRenderersEvent.RegisterRenderers event) {
        try {
            event.registerEntityRenderer(EntityTypeKeys.keyEntity(), NoopRenderer::new);
            renderers = "success";
        } catch (Throwable t) {
            renderers = "fail: " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    /** The particle and menu screen listeners, subscribed as a class. */
    public static final class Listeners {
        @SubscribeEvent
        public static void onParticles(RegisterParticleProvidersEvent event) {
            particles = true;
        }

        @SubscribeEvent
        public static void onMenuScreens(RegisterMenuScreensEvent event) {
            menuScreens = true;
        }
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        if (reported) return;
        reported = true;
        if (renderers == null) log("fail: the renderer event was not posted");
        else if (!particles) log("fail: the particle event was not posted");
        else if (!menuScreens) log("fail: the menu screen event was not posted");
        else log(renderers);
    }

    private static void log(String result) {
        LoggerFactory.getLogger("Retromod-Test-NeoForge").info("[Retromod-Test-NeoForge] {}: {}", CASE, result);
    }
}
