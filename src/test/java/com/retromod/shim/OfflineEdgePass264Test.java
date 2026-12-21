/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.embedder.ModVersionInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** An offline transform whose declared version has no chain still takes the 26.4 moves a running 26.4 game gives the mod. */
class OfflineEdgePass264Test {

    private static final String MOVED_FORMAT = "com/mojang/renderpearl/api/vertex/VertexFormat";
    private static final String FORMAT = "com/mojang/blaze3d/vertex/VertexFormat";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.setModSourceVersion(null);
        t.clearRedirectsForTesting();
    }

    @Test
    void aWildcardVersionWithNoChainTakesThe26_4Moves() {
        RetromodTransformer t = registeredFor("1.16.*");
        assertEquals(FORMAT, t.getClassRedirects().get(MOVED_FORMAT),
                "26.4 moved the vertex format back, so a 1.16 jar's stand-ins must not keep 26.3's name");
        assertNull(t.getClassRedirects().get(FORMAT), "and no move of the restored name may be left to form a cycle");
    }

    @Test
    void aModBuiltFor26_4TakesNoneOfThem() {
        RetromodTransformer t = registeredFor("26.4");
        assertNull(t.getClassRedirects().get(MOVED_FORMAT), "a 26.4 jar never names 26.3's class");
    }

    // An empty chain, as findTranslationShims gives a declared version it cannot place.
    private static RetromodTransformer registeredFor(String source) {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        t.setModSourceVersion(source);
        ModVersionInfo info = new ModVersionInfo("fixture", "1.0", source, "fabric", "1", Set.of(), Set.of(), false);
        OfflineRegistration.register(t, new ShimRegistry(), info, "26.4", List.of());
        return t;
    }
}
