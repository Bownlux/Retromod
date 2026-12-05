/*
 * Retromod Test Mod (Forge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.forge.mixin;

import com.retromod.testmod.forge.GrownShadowProbe;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** A shadow of 1.20.1's float getGravity(), a double getDefaultGravity() on later hosts (#443). */
@Mixin(ThrowableProjectile.class)
public abstract class LegacyThrownGravityMixin implements GrownShadowProbe {

    @Shadow
    protected abstract float getGravity();

    @Override
    public double retromod$oldShadowValue() {
        return getGravity();
    }
}
