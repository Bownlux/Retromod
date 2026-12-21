/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testold;

import com.retromod.testmod.TestPhases;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

import java.util.List;

/** Runs the cases for 1.19.2 APIs from a jar that declares 1.19.2, as a real mod of that version would. */
public class RetromodTestOld implements ModInitializer {

    @Override
    public void onInitialize() {
        // Both register content, so they run before the registries freeze.
        TestPhases.run("old-common-init", List.of(new Test93OldMenuTypeConstructor(), new Test108OldCreativeTabs()));
        // The creative tab check needs the server's worlds.
        ServerLifecycleEvents.SERVER_STARTED.register(server -> TestPhases.run("old-server-started",
                List.of(Test108OldCreativeTabs.checkOnServer(server))));
    }
}
