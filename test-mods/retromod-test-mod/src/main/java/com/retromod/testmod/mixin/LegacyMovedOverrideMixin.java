/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.mixin;

import com.retromod.testmod.probe.MovedHookProbe;
import net.minecraft.entity.projectile.thrown.SnowballEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A hook on the snowball's own status handler, which 26.4 removed so the shared ThrowableBallProjectile one runs. */
@Mixin(SnowballEntity.class)
public abstract class LegacyMovedOverrideMixin {

    @Inject(method = "handleStatus", at = @At("TAIL"))
    private void retromod$countStatus(byte status, CallbackInfo ci) {
        MovedHookProbe.snowballStatus++;
    }
}
