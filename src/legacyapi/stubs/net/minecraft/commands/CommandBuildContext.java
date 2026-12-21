// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.commands;

public interface CommandBuildContext extends net.minecraft.core.HolderLookup.Provider {
    static CommandBuildContext simple(net.minecraft.core.HolderLookup.Provider registries, net.minecraft.world.flag.FeatureFlagSet features) {
        throw new UnsupportedOperationException();
    }
    // 26.4 shape: the build context carries only the enabled features.
    static CommandBuildContext simple(net.minecraft.world.flag.FeatureFlagSet features) { throw new UnsupportedOperationException(); }
}
