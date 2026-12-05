/*
 * Retromod Test Mod (NeoForge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.neoforge.mixin;

import com.retromod.testmod.neoforge.GrownShadowProbe;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** A shadow of 1.20.4's Player.isAboveGround(), which 1.20.5 gave the step height as a parameter (#443). */
@Mixin(Player.class)
public abstract class LegacyPlayerAboveGroundMixin implements GrownShadowProbe {

    @Shadow
    protected abstract boolean isAboveGround();

    @Override
    public double retromod$oldShadowValue() {
        return isAboveGround() ? 1 : 0;
    }
}
