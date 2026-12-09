/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleTextureSheet;
import net.minecraft.client.particle.SpriteBillboardParticle;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.world.ClientWorld;

import java.lang.reflect.Method;

/**
 * Old particles on hosts from 1.21.9, which made the particle group and the quad layer abstract (#451): one that
 * extends Particle directly, as Shimmer's flame wrapper does, and a translucent sheet particle.
 */
public final class Test103OldParticleGroup implements Test {

    @Override
    public String description() {
        return "an old particle without a group is filed by the engine, and a translucent sheet particle has a translucent layer";
    }

    @Override
    public TestResult run() {
        MinecraftClient client = MinecraftClient.getInstance();
        ClientWorld world = client.world;
        if (world == null) return TestResult.fail("no client world to build particles in");
        Wrapper wrapper = new Wrapper(world, 0.5, 300.0, 0.5);
        Mist mist = new Mist(world, 0.5, 300.0, 0.5);
        // Hosts before 1.21.9 have neither method, and the particles there are what they always were.
        Method group = hostMethod(wrapper.getClass(), "getGroup", "method_74274");
        if (group == null) return TestResult.success();
        try {
            // The engine asks a particle for its group when it files it on the next tick; a missing one threw AbstractMethodError.
            client.particleManager.addParticle(wrapper);
            client.particleManager.tick();
            Object filed = group.invoke(wrapper);
            if (filed == null || !filed.toString().contains("NO_RENDER")) {
                return TestResult.fail("the wrapper was filed under " + filed + ", which would cast it to a quad particle");
            }
            // The mist is not added: it has no sprite, which the quad path reads when it draws.
            Method layerMethod = hostMethod(mist.getClass(), "getLayer", "method_74255");
            Object layer = layerMethod == null ? null : layerMethod.invoke(mist);
            Method translucent = layer == null ? null : hostMethod(layer.getClass(), "translucent", "comp_4894");
            if (translucent == null || !Boolean.TRUE.equals(translucent.invoke(layer))) {
                return TestResult.fail("the translucent mist's layer is " + layer);
            }
            return TestResult.success();
        } catch (Throwable t) {
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            return TestResult.fail(cause.getClass().getSimpleName() + ": " + cause.getMessage());
        }
    }

    /** The host's no-argument method under either of its names, from the particle's class up. */
    private static Method hostMethod(Class<?> type, String mojang, String intermediary) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                if (method.getParameterCount() == 0 && (method.getName().equals(mojang) || method.getName().equals(intermediary))) {
                    method.setAccessible(true);
                    return method;
                }
            }
        }
        return null;
    }

    /** Wraps nothing and draws through the old custom render path, as Shimmer's bloom wrapper does. */
    static final class Wrapper extends Particle {
        Wrapper(ClientWorld world, double x, double y, double z) {
            super(world, x, y, z);
            this.maxAge = 1;
        }

        @Override
        public void buildGeometry(VertexConsumer vertexConsumer, Camera camera, float tickDelta) {
        }

        @Override
        public ParticleTextureSheet getType() {
            return ParticleTextureSheet.CUSTOM;
        }
    }

    /** A sheet particle that fades, so its old sheet was the translucent one. */
    static final class Mist extends SpriteBillboardParticle {
        Mist(ClientWorld world, double x, double y, double z) {
            super(world, x, y, z);
        }

        @Override
        public ParticleTextureSheet getType() {
            return ParticleTextureSheet.PARTICLE_SHEET_TRANSLUCENT;
        }
    }
}
