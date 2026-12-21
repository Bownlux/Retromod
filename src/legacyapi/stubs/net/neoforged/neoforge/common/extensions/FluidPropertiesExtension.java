// Compile-only stub of a NeoForge 26.4 host type for src/legacyapi; never packaged.
// Fluid.Properties implements it on the host.
package net.neoforged.neoforge.common.extensions;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.pathfinder.PathType;
import net.neoforged.neoforge.common.SoundAction;

public interface FluidPropertiesExtension {
    default Fluid.Properties descriptionId(String id) { throw new UnsupportedOperationException(); }
    default Fluid.Properties canPushEntity(boolean value) { throw new UnsupportedOperationException(); }
    default Fluid.Properties canDrown(boolean value) { throw new UnsupportedOperationException(); }
    default Fluid.Properties canExtinguish(boolean value) { throw new UnsupportedOperationException(); }
    default Fluid.Properties supportsBoating(boolean value) { throw new UnsupportedOperationException(); }
    default Fluid.Properties pathType(PathType value) { throw new UnsupportedOperationException(); }
    default Fluid.Properties adjacentPathType(PathType value) { throw new UnsupportedOperationException(); }
    default Fluid.Properties canHydrate(boolean value) { throw new UnsupportedOperationException(); }
    default Fluid.Properties lightEmission(int value) { throw new UnsupportedOperationException(); }
    default Fluid.Properties rarity(Rarity value) { throw new UnsupportedOperationException(); }
    default Fluid.Properties sound(SoundAction action, SoundEvent sound) { throw new UnsupportedOperationException(); }
    default Fluid.Properties dripstoneTransfer(double chance, net.minecraft.core.particles.ParticleOptions particle,
            java.util.function.Supplier<? extends net.minecraft.world.level.block.Block> cauldron, SoundEvent sound) {
        throw new UnsupportedOperationException();
    }
}
