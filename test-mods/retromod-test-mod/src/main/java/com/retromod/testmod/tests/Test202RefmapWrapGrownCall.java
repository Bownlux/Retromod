/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import com.retromod.testmod.probe.WrappedCallProbe;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

/** An old Yarn @WrapOperation on a call that gained an argument runs and hands the call every argument. */
public final class Test202RefmapWrapGrownCall implements Test {

    @Override
    public String description() {
        return "an old @WrapOperation on Item's tool check, which gained the stack, runs and keeps the check's answer";
    }

    @Override
    public TestResult run() {
        // LegacyItemStackToolWrapMixin wraps the call this makes; a diamond pickaxe is the right tool for stone.
        int before = WrappedCallProbe.toolChecks;
        boolean correct = new ItemStack(Items.DIAMOND_PICKAXE).isSuitableFor(Blocks.STONE.getDefaultState());
        if (WrappedCallProbe.toolChecks == before) {
            return TestResult.fail("the wrap did not run, so Mixin refused it or its point found nothing");
        }
        if (!correct) return TestResult.fail("a diamond pickaxe is not the right tool for stone, so the wrapped call lost its stack");
        return TestResult.success();
    }
}
