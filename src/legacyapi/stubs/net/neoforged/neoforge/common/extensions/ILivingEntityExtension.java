// Compile-only stub of a NeoForge 26.4 host type for src/legacyapi; never packaged.
// LivingEntity implements it on the host.
package net.neoforged.neoforge.common.extensions;

import net.minecraft.world.level.material.Fluid;

public interface ILivingEntityExtension extends IEntityExtension {
    default boolean canBreatheUnderFluid(Fluid fluid) { throw new UnsupportedOperationException(); }
}
