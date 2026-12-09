/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge.mixin;

import com.retromod.testmod.neoforge.GrownShadowProbe;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** A shadow of 1.20.4's float getGravity(), a double getDefaultGravity() from 1.20.5 (#443). */
@Mixin(ThrowableProjectile.class)
public abstract class LegacyThrownGravityMixin implements GrownShadowProbe {

    @Shadow
    protected abstract float getGravity();

    @Override
    public double retromod$oldShadowValue() {
        return getGravity();
    }
}
