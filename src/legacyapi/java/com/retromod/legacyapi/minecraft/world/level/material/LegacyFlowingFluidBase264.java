/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.material;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.FogType;

/** 26.3's {@code FlowingFluid} as the base of an old fluid class on 26.4, which builds fluids from settings; it links only on 26.4 and newer. */
public abstract class LegacyFlowingFluidBase264 extends FlowingFluid {

    protected LegacyFlowingFluidBase264() {
        // 26.3 had no settings: an old fluid answers its sound, particle, resistance and ticking through its own overrides.
        super(Fluid.Properties.of());
    }

    /** 26.3's form, which every old fluid declares. */
    protected abstract boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, Fluid other, Direction direction);

    /** 26.4's form passes the other fluid's state, so the old override reads its fluid. */
    protected boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, FluidState other, Direction direction) {
        return canBeReplacedWith(state, level, pos, other.getType(), direction);
    }

    @Override
    public float getDrag() {
        return LegacyFluidSettings264.drag(this);
    }

    @Override
    public float getFallDistanceMultiplier() {
        return LegacyFluidSettings264.fallDistanceMultiplier(this);
    }

    /** 26.4's liquid block asks its fluid; 26.3's answered from the lava tag. */
    @Override
    public boolean isPathfindable() {
        return LegacyFluidSettings264.pathfindable(this);
    }

    @Override
    public double getFlowScale(Level level) {
        return LegacyFluidSettings264.flowScale(this, level, super.getFlowScale(level));
    }

    @Override
    public FogType getFogType() {
        return LegacyFluidSettings264.fogType(this, super.getFogType());
    }

    @Override
    public boolean getUseCameraPositionForFogDetection() {
        return LegacyFluidSettings264.cameraFog(this, super.getUseCameraPositionForFogDetection());
    }
}
