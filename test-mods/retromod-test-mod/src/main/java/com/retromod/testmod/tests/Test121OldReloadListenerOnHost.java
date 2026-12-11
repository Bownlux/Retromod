/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;

/** Test120's reload listener loaded and applied while the server loaded its data. */
public final class Test121OldReloadListenerOnHost implements Test {

    @Override
    public String description() {
        return "an old reload listener with a profiler ran its load and apply";
    }

    @Override
    public TestResult run() {
        int loads = Test120OldResourceConditionsAndKeys.LOADS.get();
        int applies = Test120OldResourceConditionsAndKeys.APPLIES.get();
        if (loads < 1 || applies < 1) {
            return TestResult.fail("the old reload listener ran load " + loads + " and apply " + applies + " times");
        }
        return TestResult.success();
    }
}
