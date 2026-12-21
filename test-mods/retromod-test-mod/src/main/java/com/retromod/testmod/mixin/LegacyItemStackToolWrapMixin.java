/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.retromod.testmod.probe.WrappedCallProbe;
import net.minecraft.block.BlockState;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** An old wrap of a call that gained an argument, which only the refmap relates to the host. */
@Mixin(ItemStack.class)
public abstract class LegacyItemStackToolWrapMixin {

    // 1.20.5 gave Item's tool check the stack first. The refmap repair moves the point to that call, so the handler must
    // take the stack too and hand it to Operation.call, or Mixin refuses the whole mixin.
    @WrapOperation(method = "isSuitableFor",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/item/Item;isSuitableFor(Lnet/minecraft/block/BlockState;)Z"))
    private boolean retromod$countToolCheck(Item item, BlockState state, Operation<Boolean> original) {
        WrappedCallProbe.toolChecks++;
        return original.call(item, state);
    }
}
