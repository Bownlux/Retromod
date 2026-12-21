/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import com.retromod.testmod.probe.MovedHookProbe;
import net.minecraft.block.Blocks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.crash.CrashReportSection;
import net.minecraft.util.math.BlockPos;

/** An old hook on a static method 26.4 moved unchanged to another class runs there, as the mod's own call does. */
public final class Test215MovedStaticHook implements Test {

    private final MinecraftServer server;

    public Test215MovedStaticHook(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public String description() {
        return "a hook on CrashReportSection.addBlockInfo runs on 26.4, where the method lives in CrashReportUtil";
    }

    @Override
    public TestResult run() {
        // LegacyMovedStaticMixin counts each call; the call itself follows the method through Retromod's redirect.
        CrashReportSection section = new CrashReportSection("Retromod test");
        int before = MovedHookProbe.blockDetails;
        CrashReportSection.addBlockInfo(section, server.getOverworld(), BlockPos.ORIGIN, Blocks.STONE.getDefaultState());
        if (MovedHookProbe.blockDetails == before + 1) return TestResult.success();
        return TestResult.fail("the hook ran " + (MovedHookProbe.blockDetails - before)
                + " time(s) for one call, so it did not follow the method to its new class");
    }
}
