/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testing;

import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.lang.reflect.Field;
import java.util.List;

/** Starts every test class without the host answers that bridges cache for the life of the JVM. */
public final class HostAnswerIsolation implements BeforeAllCallback, AfterAllCallback {

    // Each class reads its host once and keeps the answer, as one game or CLI run has one host. A test that reads
    // through a stand-in host, such as one set as the context class loader, left its answer for every later class, so
    // the suite passed or failed by class order (main's CI on 1.4.0-snapshot.7).
    private static final List<String[]> CACHED_ANSWERS = List.of(
            new String[] {"com.retromod.shim.common.LegacyRegistryKeyRenames263", "hostRenamed"},
            new String[] {"com.retromod.shim.common.LegacyRegistryKeyRenames263", "hostDroppedBuiltInFeature"},
            new String[] {"com.retromod.shim.common.LegacyBreathingOverrideAdapter", "hostNeedsRepair"},
            new String[] {"com.retromod.shim.common.LegacyBreathingOverrideAdapter", "hostHook"},
            new String[] {"com.retromod.shim.common.LegacyDestroyParticlesBridge", "hostMoved"},
            new String[] {"com.retromod.shim.forge.LegacyLazyLambdaAdapter", "hostLazyIsClass"});

    @Override
    public void beforeAll(ExtensionContext context) throws Exception {
        clear();
    }

    @Override
    public void afterAll(ExtensionContext context) throws Exception {
        clear();
    }

    // A renamed field fails here, so the list cannot silently stop covering a cache.
    private static void clear() throws Exception {
        for (String[] answer : CACHED_ANSWERS) {
            Field field = Class.forName(answer[0]).getDeclaredField(answer[1]);
            field.setAccessible(true);
            field.set(null, null);
        }
    }
}
