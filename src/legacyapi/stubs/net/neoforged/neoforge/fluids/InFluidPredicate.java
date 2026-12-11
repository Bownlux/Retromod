// Compile-only stub of a NeoForge 26.4 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.fluids;

import net.minecraft.core.Holder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.Fluid;

public interface InFluidPredicate<E extends Entity> {
    boolean test(E entity, Holder<Fluid> fluid, double height);
}
