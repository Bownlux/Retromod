/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;

/** #451: an old particle without the group 1.21.9 made abstract, and a translucent sheet particle without a layer. Client only. */
final class ParticleGroupCase {

    private static final String CASE = "An old particle is filed under a group, and a translucent sheet particle has a translucent layer (in a world)";
    private static boolean checked;

    private ParticleGroupCase() {}

    static void register() {
        try {
            NeoForge.EVENT_BUS.addListener(ParticleGroupCase::onClientTick);
        } catch (Throwable t) {
            log("fail: " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        if (checked || client.level == null) return;
        checked = true;
        try {
            Wrapper wrapper = new Wrapper(client.level, 0.5, 300.0, 0.5);
            Mist mist = new Mist(client.level, 0.5, 300.0, 0.5);
            Method group = hostMethod(wrapper.getClass(), "getGroup");
            // Hosts before 1.21.9 have neither method, and the particles there are what they always were.
            if (group == null) {
                log("skipped: this host files particles by render type");
                return;
            }
            // The engine asks a particle for its group when it files it on the next tick; a missing one threw AbstractMethodError.
            client.particleEngine.add(wrapper);
            client.particleEngine.tick();
            Object filed = group.invoke(wrapper);
            // The mist is not added: it has no sprite, which the quad path reads when it draws.
            Object layer = hostMethod(mist.getClass(), "getLayer").invoke(mist);
            Method translucent = hostMethod(layer.getClass(), "translucent");
            if (!String.valueOf(filed).contains("NO_RENDER")) log("fail: the wrapper was filed under " + filed);
            else if (!Boolean.TRUE.equals(translucent.invoke(layer))) log("fail: the translucent mist's layer is " + layer);
            else log("success");
        } catch (Throwable t) {
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            log("fail: " + cause.getClass().getSimpleName() + ": " + cause.getMessage());
        }
    }

    private static Method hostMethod(Class<?> type, String name) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                if (method.getParameterCount() == 0 && method.getName().equals(name)) {
                    method.setAccessible(true);
                    return method;
                }
            }
        }
        return null;
    }

    private static void log(String result) {
        LoggerFactory.getLogger("Retromod-Test-NeoForge").info("[Retromod-Test-NeoForge] {}: {}", CASE, result);
    }

    /** Draws through the old custom render path, as Shimmer's bloom wrapper does. */
    static final class Wrapper extends Particle {
        Wrapper(ClientLevel level, double x, double y, double z) {
            super(level, x, y, z);
            this.lifetime = 1;
        }

        @Override
        public void render(VertexConsumer consumer, Camera camera, float partialTick) {
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.CUSTOM;
        }
    }

    /** A sheet particle that fades, so its old sheet was the translucent one. */
    static final class Mist extends TextureSheetParticle {
        Mist(ClientLevel level, double x, double y, double z) {
            super(level, x, y, z);
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }
    }
}
