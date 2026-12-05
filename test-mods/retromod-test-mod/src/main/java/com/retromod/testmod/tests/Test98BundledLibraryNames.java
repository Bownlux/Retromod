/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import dev.onyxstudios.cca.api.v3.component.ComponentProvider;

/** A mod keeps the names of a library it bundles when no newer copy is installed (#443, Cardinal Components 5). */
public final class Test98BundledLibraryNames implements Test {

    @Override
    public String description() {
        return "a bundled Cardinal Components 5 keeps its dev.onyxstudios names in the mod that ships it";
    }

    @Override
    public TestResult run() {
        // Moved to org.ladysnake, the reference has no class to reach, because only CCA 5 copies are loaded.
        // A real CCA 5 bundled by another mod replaces the stand-in, which shares its mod id; either keeps the name.
        try {
            String name = ComponentProvider.class.getName();
            return name.equals("dev.onyxstudios.cca.api.v3.component.ComponentProvider") ? TestResult.success()
                    : TestResult.fail("the mod names " + name);
        } catch (Throwable t) {
            return TestResult.fail(t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }
}
