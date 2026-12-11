/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.fabricmc.fabric.api.screenhandler.v1.ScreenHandlerRegistry;
import net.minecraft.registry.Registries;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.util.Identifier;

/** The old ScreenHandlerRegistry, which Fabric API removed in 1.20.5, registers plain and extended menu types. */
@SuppressWarnings("deprecation")
public final class Test131OldScreenHandlerRegistry implements Test {

    static final Identifier SIMPLE_ID = new Identifier("retromod_test", "old_simple_menu");
    static final Identifier EXTENDED_ID = new Identifier("retromod_test", "old_extended_menu");
    private static ScreenHandlerType<?> simpleType;

    @Override
    public String description() {
        return "old ScreenHandlerRegistry.registerSimple and registerExtended register menu types";
    }

    /** The plain menu type this case registered, for the client case that gives it a screen. */
    public static ScreenHandlerType<?> simpleType() {
        return simpleType;
    }

    @Override
    public TestResult run() {
        // Menu types register before the registries freeze, so this runs at common init.
        try {
            simpleType = ScreenHandlerRegistry.registerSimple(SIMPLE_ID, (syncId, inventory) -> null);
            ScreenHandlerType<?> extended = ScreenHandlerRegistry.registerExtended(EXTENDED_ID,
                    (syncId, inventory, buf) -> null);
            if (Registries.SCREEN_HANDLER.get(SIMPLE_ID) != simpleType) {
                return TestResult.fail("the simple menu type is not registered under " + SIMPLE_ID);
            }
            if (Registries.SCREEN_HANDLER.get(EXTENDED_ID) != extended) {
                return TestResult.fail("the extended menu type is not registered under " + EXTENDED_ID);
            }
            return extended instanceof ExtendedScreenHandlerType<?> ? TestResult.success()
                    : TestResult.fail("registerExtended built " + extended);
        } catch (Throwable t) {
            return TestResult.fail(t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }
}
