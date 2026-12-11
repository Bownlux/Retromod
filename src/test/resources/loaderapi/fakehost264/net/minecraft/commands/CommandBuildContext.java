package net.minecraft.commands;

import net.minecraft.world.flag.FeatureFlagSet;

public interface CommandBuildContext {
    FeatureFlagSet enabledFeatures();
    static CommandBuildContext simple(FeatureFlagSet features) { return () -> features; }
}
