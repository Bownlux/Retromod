/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.fabric.v26.FabricApi26Provider;
import com.retromod.loaderapi.fabric.v26.HostSurface;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fabric API 0.170.0 for 26.4.1 changed only internal command members, so 26.4.1 takes 26.4's rows with no warning. */
class Host2641RowsTest {

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String savedHost = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void tearDown() {
        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = savedHost;
    }

    @Test
    @DisplayName("The runtime registers the same rows on 26.4.1 as on 26.4, from the 26.4 surface")
    void sameRowsAs264() throws Exception {
        assertEquals("26.4", HostSurface.lineFor("26.4.1"));
        Set<String> on264 = registeredOn("26.4");
        assertFalse(on264.isEmpty(), "26.4 registers rows");
        assertEquals(on264, registeredOn("26.4.1"));
    }

    @Test
    @DisplayName("26.4.1 is a host the runtime knows, so it logs no newer-host warning")
    void noNewerHostWarning() throws Exception {
        assertFalse(RetromodVersion.mcVersionExceeds("26.4.1", FabricApi26Provider.NEWEST_KNOWN_HOST));
        assertTrue(RetromodVersion.mcVersionExceeds("26.5", FabricApi26Provider.NEWEST_KNOWN_HOST));
        String err = LoaderApiTestSupport.captureErr(() -> registeredOn("26.4.1"));
        assertFalse(err.contains("is newer than the loader API runtime knows"), err);
    }

    // The transformer lines the runtime adds on {@code host}, starting from empty tables.
    private Set<String> registeredOn(String host) throws Exception {
        transformer.clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = host;
        Set<String> before = lines();
        try (AutoCloseable runtime = LoaderApiTestSupport.runtimeOn(LoaderApiTestSupport.fabricProvider())) {
            LoaderApiRuntime.prepare(transformer, new LoaderApiContext("fabric", host,
                    LoaderApiContext.TransformPath.TEST, null));
        }
        Set<String> added = new TreeSet<>(lines());
        added.removeAll(before);
        return added;
    }

    private Set<String> lines() {
        Set<String> lines = new TreeSet<>();
        for (String line : transformer.registrationLines()) {
            if (line.startsWith("transformer.")) lines.add(line);
        }
        return lines;
    }
}
