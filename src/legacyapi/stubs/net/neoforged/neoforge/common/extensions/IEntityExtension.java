// Compile-only stub of a NeoForge 26.4 host type for src/legacyapi; never packaged.
// Entity implements it on the host.
package net.neoforged.neoforge.common.extensions;

import net.minecraft.core.Holder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.InFluidPredicate;

public interface IEntityExtension {
    default boolean isEyeInFluid(Fluid fluid) { throw new UnsupportedOperationException(); }
    default double getFluidHeight(Fluid fluid) { throw new UnsupportedOperationException(); }
    default Fluid getFirstEyeInFluid() { throw new UnsupportedOperationException(); }
    default double getFluidMotionScale(Fluid fluid) { throw new UnsupportedOperationException(); }
    default boolean isInFluidMatching(InFluidPredicate<Entity> predicate) { throw new UnsupportedOperationException(); }
    default boolean isPushedByFluid(Fluid fluid) { throw new UnsupportedOperationException(); }
    default boolean dismountsUnderFluid(Holder<Fluid> fluid, Entity rider) { throw new UnsupportedOperationException(); }
}
