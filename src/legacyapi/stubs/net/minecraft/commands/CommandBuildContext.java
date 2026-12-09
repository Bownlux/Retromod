// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.commands;

public interface CommandBuildContext extends net.minecraft.core.HolderLookup.Provider {
    static CommandBuildContext simple(net.minecraft.core.HolderLookup.Provider registries, net.minecraft.world.flag.FeatureFlagSet features) {
        throw new UnsupportedOperationException();
    }
}
