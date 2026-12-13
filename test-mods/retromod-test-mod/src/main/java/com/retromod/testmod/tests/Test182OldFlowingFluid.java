/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.fluid.FlowableFluid;
import net.minecraft.fluid.Fluid;
import net.minecraft.fluid.FluidState;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.state.StateManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import net.minecraft.world.WorldView;

/** A mod's own flowing fluid in two forms and its own plain fluid, which 26.4 builds from settings and keeps as one fluid. */
public final class Test182OldFlowingFluid implements Test {

    private static final String MOD = "retromod_test_mod";

    @Override
    public String description() {
        return "an old flowing fluid and an old plain fluid build, register, answer their states and name their buckets";
    }

    @Override
    public TestResult run() {
        // Registered like any mod fluid, so it runs before the registries freeze.
        Fluid still = Registry.register(Registries.FLUID, new Identifier(MOD, "old_goo"), new OldGoo.Still());
        Registry.register(Registries.FLUID, new Identifier(MOD, "old_goo_flowing"), new OldGoo.Flowing());
        Fluid milk = Registry.register(Registries.FLUID, new Identifier(MOD, "old_milk"), new OldMilk());
        FluidState full = still.getDefaultState();
        if (!full.isStill() || full.getLevel() != 8) return TestResult.fail("the source form's default state is " + full);
        // Asked through Fluid, as the game and other mods ask; 26.4 answers an id, which has to name the same item.
        if (still.getBucketItem() != Items.BUCKET) return TestResult.fail("the flowing fluid's bucket is " + still.getBucketItem());
        if (milk.getBucketItem() != Items.MILK_BUCKET) return TestResult.fail("the plain fluid's bucket is " + milk.getBucketItem());
        return milk.getDefaultState().isStill() ? TestResult.success()
                : TestResult.fail("the plain fluid's default state is not a source");
    }

    /** A flowing fluid as 1.20.1 to 26.3 mods write one: an abstract class with a source and a flowing form. */
    public abstract static class OldGoo extends FlowableFluid {
        @Override public Fluid getFlowing() { return this; }
        @Override public Fluid getStill() { return this; }
        @Override public boolean isInfinite(World world) { return false; }
        @Override public void beforeBreakingBlock(WorldAccess world, BlockPos pos, BlockState state) {}
        @Override public int getFlowSpeed(WorldView world) { return 4; }
        @Override public int getLevelDecreasePerBlock(WorldView world) { return 1; }
        @Override public Item getBucketItem() { return Items.BUCKET; }
        @Override public boolean canBeReplacedWith(FluidState state, BlockView world, BlockPos pos, Fluid fluid, Direction direction) {
            return false;
        }
        @Override public int getTickRate(WorldView world) { return 5; }
        @Override public float getBlastResistance() { return 100.0F; }
        @Override public BlockState toBlockState(FluidState state) { return Blocks.AIR.getDefaultState(); }

        public static final class Still extends OldGoo {
            @Override public boolean isStill(FluidState state) { return true; }
            @Override public int getLevel(FluidState state) { return 8; }
        }

        public static final class Flowing extends OldGoo {
            // The flowing form added the level property, which 26.4's fluid already has.
            @Override public void appendProperties(StateManager.Builder<Fluid, FluidState> builder) {
                super.appendProperties(builder);
                builder.add(LEVEL);
            }
            @Override public boolean isStill(FluidState state) { return false; }
            @Override public int getLevel(FluidState state) { return state.get(LEVEL); }
        }
    }

    /** A plain fluid with no flowing form, as Balm's milk is. */
    public static final class OldMilk extends Fluid {
        @Override public Item getBucketItem() { return Items.MILK_BUCKET; }
        @Override public boolean canBeReplacedWith(FluidState state, BlockView world, BlockPos pos, Fluid fluid, Direction direction) {
            return true;
        }
        @Override public Vec3d getVelocity(BlockView world, BlockPos pos, FluidState state) { return Vec3d.ZERO; }
        @Override public int getTickRate(WorldView world) { return 0; }
        @Override public float getBlastResistance() { return 0.0F; }
        @Override public float getHeight(FluidState state, BlockView world, BlockPos pos) { return 0.0F; }
        @Override public float getHeight(FluidState state) { return 0.0F; }
        @Override public BlockState toBlockState(FluidState state) { return Blocks.AIR.getDefaultState(); }
        @Override public boolean isStill(FluidState state) { return true; }
        @Override public int getLevel(FluidState state) { return 0; }
        @Override public VoxelShape getShape(FluidState state, BlockView world, BlockPos pos) { return VoxelShapes.empty(); }
    }
}
