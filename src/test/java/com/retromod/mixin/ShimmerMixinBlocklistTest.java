/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.mixin;

import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/** #451: Shimmer's particle wrapper, whose particles lack 1.21.9's abstract getGroup, is left out from 1.21.9 on. */
class ShimmerMixinBlocklistTest {

    private static final List<String> MIXINS = List.of(
            "com/lowdragmc/shimmer/fabric/core/mixins/ParticleEngineMixin",
            "com/lowdragmc/shimmer/forge/core/mixins/ForgeParticleEngineMixin");

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        MixinBlocklist.resetForTesting();
    }

    @Test
    @DisplayName("only the particle wrap goes, and only from 1.21.9, for the Fabric and Forge builds")
    void particleWrapIsStrippedFrom1_21_9() {
        for (String mixin : MIXINS) {
            for (String host : List.of("1.21.9", "26.3")) {
                RetromodVersion.TARGET_MC_VERSION = host;
                MixinBlocklist.resetForTesting();
                assertFalse(MixinBlocklist.isFullStrip(mixin), mixin + " on " + host + ": its other handlers stay");
                assertEquals(Set.of("injectCreateParticle"), Set.copyOf(MixinBlocklist.methodsToStrip(mixin)), mixin + " on " + host);
            }

            RetromodVersion.TARGET_MC_VERSION = "1.21.8";
            MixinBlocklist.resetForTesting();
            assertNull(MixinBlocklist.methodsToStrip(mixin), mixin + ": 1.21.8 particles still answer getRenderType");
        }
    }
}
