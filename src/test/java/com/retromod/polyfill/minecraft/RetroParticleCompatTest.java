/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.polyfill.minecraft;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The run-time halves of the particle bridges: the items atlas layer and the moved color setters. */
class RetroParticleCompatTest {

    record Id(String path) {}

    static final class Pipeline {}

    /** 1.21.11's layers: terrain on the block atlas, items on their own, and two on the particle atlas. */
    record Layer1211(boolean translucent, Id textureAtlasLocation, Pipeline pipeline) {
        public static final Layer1211 TERRAIN = new Layer1211(false, new Id("blocks"), new Pipeline());
        public static final Layer1211 ITEMS = new Layer1211(false, new Id("items"), new Pipeline());
        public static final Layer1211 OPAQUE = new Layer1211(false, new Id("particles"), new Pipeline());
        public static final Layer1211 TRANSLUCENT = new Layer1211(true, new Id("particles"), new Pipeline());
    }

    /** 1.21.9's and 1.21.10's layers, before items had an atlas of their own. */
    record Layer1219(boolean translucent, Id textureAtlasLocation, Pipeline pipeline) {
        public static final Layer1219 TERRAIN = new Layer1219(false, new Id("blocks"), new Pipeline());
        public static final Layer1219 OPAQUE = new Layer1219(false, new Id("particles"), new Pipeline());
        public static final Layer1219 TRANSLUCENT = new Layer1219(true, new Id("particles"), new Pipeline());
    }

    public static final class Sprite {
        private final Id atlas;

        Sprite(String atlas) {
            this.atlas = new Id(atlas);
        }

        public Id atlasLocation() {
            return atlas;
        }
    }

    @Test
    @DisplayName("an old terrain-sheet particle with an item sprite takes 1.21.11's items layer, and a block sprite keeps terrain")
    void terrainSheetFollowsTheSpriteAtlas() {
        assertSame(Layer1211.ITEMS, RetroParticleCompat.atlasLayer(new Sprite("items"), Layer1211.TERRAIN),
                "the terrain layer draws from the block atlas, where 1.21.11's item sprites no longer are");
        assertSame(Layer1211.TERRAIN, RetroParticleCompat.atlasLayer(new Sprite("blocks"), Layer1211.TERRAIN));
        assertSame(Layer1211.TERRAIN, RetroParticleCompat.atlasLayer(null, Layer1211.TERRAIN), "a particle without a sprite yet");
    }

    @Test
    @DisplayName("before 1.21.11 every old terrain-sheet particle keeps the terrain layer, whose atlas held item sprites too")
    void noItemsLayerBefore1_21_11() {
        assertSame(Layer1219.TERRAIN, RetroParticleCompat.atlasLayer(new Sprite("particles"), Layer1219.TERRAIN));
        assertSame(Layer1219.TERRAIN, RetroParticleCompat.atlasLayer(new Sprite("blocks"), Layer1219.TERRAIN));
    }

    static class QuadParticle {
        float red;
        float alpha;

        public void setColor(float red, float green, float blue) {
            this.red = red;
        }

        public void setAlpha(float alpha) {
            this.alpha = alpha;
        }
    }

    static final class TintedQuad extends QuadParticle {
    }

    static final class DirectParticle {
    }

    @Test
    @DisplayName("an old setColor call that named Particle reaches the particle's own setter, and a particle without one is left alone")
    void movedSettersReachTheParticle() {
        TintedQuad quad = new TintedQuad();
        RetroParticleCompat.setColor(quad, 0.25f, 0.5f, 0.75f);
        RetroParticleCompat.setAlpha(quad, 0.5f);
        assertEquals(0.25f, quad.red, "Supplementaries tints its splash through Particle.setColor, which 1.21.9 moved");
        assertEquals(0.5f, quad.alpha);

        assertDoesNotThrow(() -> RetroParticleCompat.setColor(new DirectParticle(), 1f, 1f, 1f),
                "a particle that draws nothing has nowhere to put a color");
        assertDoesNotThrow(() -> RetroParticleCompat.setAlpha(null, 1f));
    }
}
