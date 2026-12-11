/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.entity.event.v1.EntitySleepEvents;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.BlockPos;

/** The old ALLOW_SLEEP_TIME event, which Comforts registers at startup and 26.1 Fabric API no longer has. */
public final class Test139OldSleepTimeEvent implements Test {

    /** What the callback answers for the probe call, which passes no player. */
    private static ActionResult answer = ActionResult.PASS;

    @Override
    public String description() {
        return "old EntitySleepEvents.ALLOW_SLEEP_TIME registers and its invoker answers in the old shape";
    }

    @Override
    public TestResult run() {
        // Real players get PASS, so the bed rule keeps deciding when they sleep.
        EntitySleepEvents.ALLOW_SLEEP_TIME.register((player, sleepingPos, vanillaResult) -> player == null ? answer : ActionResult.PASS);
        for (ActionResult expected : new ActionResult[]{ActionResult.FAIL, ActionResult.PASS}) {
            answer = expected;
            ActionResult result = EntitySleepEvents.ALLOW_SLEEP_TIME.invoker().allowSleepTime(null, BlockPos.ORIGIN, true);
            if (!expected.equals(result)) return TestResult.fail("the old invoker answered " + result + " for " + expected);
        }
        answer = ActionResult.PASS;
        return TestResult.success();
    }
}
