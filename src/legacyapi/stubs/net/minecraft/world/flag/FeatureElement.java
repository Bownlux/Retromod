// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.flag;

public interface FeatureElement {
    // A default method on the host.
    default boolean isEnabled(FeatureFlagSet flags) { throw new UnsupportedOperationException(); }
}
