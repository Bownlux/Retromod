/*
 * Retromod Test Mod (Forge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.forge.mixin;

import com.retromod.testmod.forge.GrownShadowProbe;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** A shadow of 1.20.1's Player.isAboveGround(), which later hosts gave the step height as a parameter (#443). */
@Mixin(Player.class)
public abstract class LegacyPlayerAboveGroundMixin implements GrownShadowProbe {

    @Shadow
    protected abstract boolean isAboveGround();

    @Override
    public double retromod$oldShadowValue() {
        return isAboveGround() ? 1 : 0;
    }
}
