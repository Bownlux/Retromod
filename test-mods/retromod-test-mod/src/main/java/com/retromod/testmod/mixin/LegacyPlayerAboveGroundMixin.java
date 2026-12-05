/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.mixin;

import com.retromod.testmod.probe.GrownShadowProbe;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Gravity Changer's shadow of 1.20.4's Player.isAboveGround(), which 1.21.1 gave the step height as a parameter (#443). */
@Mixin(PlayerEntity.class)
public abstract class LegacyPlayerAboveGroundMixin implements GrownShadowProbe {

    @Shadow
    protected abstract boolean method_30263();

    @Override
    public double retromod$oldShadowValue() {
        return method_30263() ? 1 : 0;
    }
}
