/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import oshi.SystemInfo;

/** Old code that reads system details through oshi 6's SystemInfo, as ResourcefulLib and AsyncParticles do. */
public final class Test192OldSystemInfo implements Test {

    @Override
    public String description() {
        return "oshi 6's new SystemInfo() still reads the operating system and the processor";
    }

    @Override
    public TestResult run() {
        // 26.4 ships oshi 7, which has no SystemInfo; Retromod asks oshi 7's factory for a provider instead.
        SystemInfo info = new SystemInfo();
        String family = info.getOperatingSystem().getFamily();
        if (family == null || family.isEmpty()) return TestResult.fail("the operating system has no family name");
        int processors = info.getHardware().getProcessor().getLogicalProcessorCount();
        return processors > 0 ? TestResult.success()
                : TestResult.fail("the processor reports " + processors + " logical processors");
    }
}
