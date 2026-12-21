/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.mixin;

import com.retromod.testmod.probe.MovedHookProbe;
import net.minecraft.block.BlockState;
import net.minecraft.util.crash.CrashReportSection;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.HeightLimitView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A hook on the crash report's static block details, which 26.4 moved unchanged to CrashReportUtil. */
@Mixin(CrashReportSection.class)
public abstract class LegacyMovedStaticMixin {

    @Inject(method = "addBlockInfo", at = @At("TAIL"))
    private static void retromod$countBlockInfo(CrashReportSection section, HeightLimitView world, BlockPos pos, BlockState state,
            CallbackInfo ci) {
        MovedHookProbe.blockDetails++;
    }
}
