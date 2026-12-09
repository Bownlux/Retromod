/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.mixin;

import com.retromod.testmod.probe.GrownShadowProbe;
import net.minecraft.entity.projectile.thrown.ThrownEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Gravity Changer's shadow of 1.20.4's float getGravity(), a double getDefaultGravity() from 1.20.5 (#443). */
@Mixin(ThrownEntity.class)
public abstract class LegacyThrownGravityMixin implements GrownShadowProbe {

    @Shadow
    protected abstract float getGravity();

    @Override
    public double retromod$oldShadowValue() {
        return getGravity();
    }
}
