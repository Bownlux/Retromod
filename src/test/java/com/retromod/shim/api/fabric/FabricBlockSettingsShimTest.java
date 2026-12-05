/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.api.fabric;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** FabricBlockSettings moves to Properties only where Fabric API dropped it and the host names Properties so (#443). */
class FabricBlockSettingsShimTest {

    private static final String FBS = "net/fabricmc/fabric/api/object/builder/v1/block/FabricBlockSettings";

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("a 1.21.1 host keeps the builder: Fabric API still ships it and the host names Properties class_4970$class_2251")
    void intermediaryHostKeepsTheBuilder() {
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        transformer.clearRedirectsForTesting();
        new FabricBlockSettingsShim().registerRedirects(transformer);
        assertNull(transformer.getClassRedirects().get(FBS),
                "Gravity Changer's plating block failed to load on 1.21.1 when the builder pointed at a Mojang name");
    }

    @Test
    @DisplayName("a 26.3 host, whose Fabric API has no builder, moves it to Properties")
    void currentHostMovesTheBuilder() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        transformer.clearRedirectsForTesting();
        new FabricBlockSettingsShim().registerRedirects(transformer);
        assertEquals("net/minecraft/world/level/block/state/BlockBehaviour$Properties",
                transformer.getClassRedirects().get(FBS));
    }
}
