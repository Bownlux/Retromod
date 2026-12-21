/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.client.screenhandler.v1.ScreenRegistry;
import net.minecraft.screen.ScreenHandlerType;

/** The old client ScreenRegistry, which Fabric API removed in 1.20.5, gives Test131's menu type a screen. */
@SuppressWarnings({"deprecation", "unchecked", "rawtypes"})
public final class Test132OldScreenRegistry implements Test {

    @Override
    public String description() {
        return "old ScreenRegistry.register gives an old menu type its screen";
    }

    @Override
    public TestResult run() {
        // Client entry points run after the common ones, so Test131 has registered its menu type.
        ScreenHandlerType<?> type = Test131OldScreenHandlerRegistry.simpleType();
        if (type == null) return TestResult.fail("Test131 did not register its menu type first");
        try {
            ScreenRegistry.Factory factory = (handler, inventory, title) -> null;
            ScreenRegistry.register((ScreenHandlerType) type, factory);
            return TestResult.success();
        } catch (Throwable t) {
            return TestResult.fail(t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }
}
