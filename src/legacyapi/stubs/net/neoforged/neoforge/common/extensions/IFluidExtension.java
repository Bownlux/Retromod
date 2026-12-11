// Compile-only stub of a NeoForge 26.4 host type for src/legacyapi; never packaged.
// Fluid implements it on the host.
package net.neoforged.neoforge.common.extensions;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.ExtendedFluidProperties;
import net.neoforged.neoforge.fluids.FluidStack;

public interface IFluidExtension {
    ExtendedFluidProperties getExtendedProperties();
    default ItemStack getBucket(FluidStack stack) { throw new UnsupportedOperationException(); }
    default boolean move(LivingEntity entity, Vec3 movement, double gravity) { throw new UnsupportedOperationException(); }
    default void setItemMovement(ItemEntity entity) { throw new UnsupportedOperationException(); }
    default boolean isVaporizedOnPlacement(Level level, BlockPos pos, FluidStack stack) { throw new UnsupportedOperationException(); }
    default void onVaporize(LivingEntity player, Level level, BlockPos pos, FluidStack stack) { throw new UnsupportedOperationException(); }
    default boolean handleCauldronDrip(Fluid fluid, Level level, BlockPos pos) { throw new UnsupportedOperationException(); }
    default FluidState getStateForPlacement(BlockAndLightGetter getter, BlockPos pos, FluidStack stack) { throw new UnsupportedOperationException(); }
}
