/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.event.client.player.ClientPickBlockApplyCallback;
import net.fabricmc.fabric.api.event.client.player.ClientPickBlockGatherCallback;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

/** The old pick block callbacks, which 1.21.4 replaced with Fabric API's server pick events. */
public final class Test140OldPickBlockEvents implements Test {

    @Override
    public String description() {
        return "old ClientPickBlockGatherCallback and ClientPickBlockApplyCallback register and fire";
    }

    @Override
    public TestResult run() {
        // Each callback leaves real picks alone: gather adds nothing and apply returns what it got.
        ClientPickBlockGatherCallback.EVENT.register((player, result) -> ItemStack.EMPTY);
        ClientPickBlockApplyCallback.EVENT.register((player, result, stack) -> stack);
        ItemStack gathered = ClientPickBlockGatherCallback.EVENT.invoker().pick(null, null);
        if (gathered == null || !gathered.isEmpty()) return TestResult.fail("the old gather invoker answered " + gathered);
        ItemStack stick = new ItemStack(Items.STICK);
        ItemStack applied = ClientPickBlockApplyCallback.EVENT.invoker().pick(null, null, stick);
        if (applied != stick) return TestResult.fail("the old apply invoker changed the stack to " + applied);
        return TestResult.success();
    }
}
