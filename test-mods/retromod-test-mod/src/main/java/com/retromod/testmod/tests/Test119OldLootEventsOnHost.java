/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;

import java.util.Set;
import java.util.TreeSet;

/** Test118's loot hooks ran while the server loaded its loot tables. */
public final class Test119OldLootEventsOnHost implements Test {

    @Override
    public String description() {
        return "old v1 and v2 loot table hooks ran for minecraft:blocks/dirt";
    }

    @Override
    public TestResult run() {
        Set<String> expected = Set.of("v2 replace minecraft:blocks/dirt", "v2 modify minecraft:blocks/dirt builtin true",
                "v1 loading minecraft:blocks/dirt");
        Set<String> seen = new TreeSet<>(Test118OldLootEvents.SEEN);
        if (!seen.containsAll(expected)) {
            return TestResult.fail("the old loot hooks saw " + seen + ", expected " + expected);
        }
        return TestResult.success();
    }
}
