/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleFactory;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleRegistry;
import net.minecraft.world.GameRules;

/** Old Fabric API game rules, registered and looked up the way a 1.20.1 mod does at startup. */
public final class Test138OldGameRuleRegistry implements Test {

    @Override
    public String description() {
        return "old GameRuleRegistry.register, GameRuleFactory and hasRegistration";
    }

    @Override
    public TestResult run() {
        // 26.1 Fabric API removed both classes; Retromod's rebuilt registration makes host rules from them.
        if (GameRuleRegistry.hasRegistration("retromodTestFlag")) {
            return TestResult.fail("hasRegistration found a rule before it was registered");
        }
        GameRules.Key<GameRules.BooleanRule> flag = GameRuleRegistry.register("retromodTestFlag", GameRules.Category.MISC,
                GameRuleFactory.createBooleanRule(true));
        GameRules.Key<GameRules.IntRule> bounded = GameRuleRegistry.register("retromodTestBounded", GameRules.Category.MISC,
                GameRuleFactory.createIntRule(3, 1, 10));
        if (flag == null || bounded == null) return TestResult.fail("GameRuleRegistry.register returned null");
        if (!GameRuleRegistry.hasRegistration("retromodTestFlag")) {
            return TestResult.fail("hasRegistration missed the rule it just registered");
        }
        return TestResult.success();
    }
}
