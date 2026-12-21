// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.material;

import net.minecraft.world.item.Item;

public abstract class Fluid {
    // 26.4's constructor; 26.3's took nothing.
    protected Fluid(Properties properties) {}
    public abstract Item getBucket();
    public final FluidState defaultFluidState() { throw new UnsupportedOperationException(); }
    public java.util.Optional<net.minecraft.sounds.SoundEvent> getPickupSound() { throw new UnsupportedOperationException(); }

    // 26.4 shape: a fluid takes its settings at construction.
    public static class Properties {
        public static Properties of() { throw new UnsupportedOperationException(); }
        public Properties bucketItem(net.minecraft.resources.ResourceKey<Item> item) { throw new UnsupportedOperationException(); }
        public Properties soundEvent(net.minecraft.sounds.SoundEvent sound) { throw new UnsupportedOperationException(); }
        public Properties explosionResistance(float resistance) { throw new UnsupportedOperationException(); }
        public Properties fallDistanceMultiplier(float multiplier) { throw new UnsupportedOperationException(); }
    }
    public net.minecraft.core.Holder.Reference<Fluid> builtInRegistryHolder() { throw new UnsupportedOperationException(); }

    // 26.4's per-fluid settings, which 26.3 decided from the fluid's tags.
    public float getDrag() { throw new UnsupportedOperationException(); }
    public float getFallDistanceMultiplier() { throw new UnsupportedOperationException(); }
    public double getFlowScale(net.minecraft.world.level.Level level) { throw new UnsupportedOperationException(); }
    public FogType getFogType() { throw new UnsupportedOperationException(); }
    public boolean getUseCameraPositionForFogDetection() { throw new UnsupportedOperationException(); }
    public boolean isPathfindable() { throw new UnsupportedOperationException(); }
}
