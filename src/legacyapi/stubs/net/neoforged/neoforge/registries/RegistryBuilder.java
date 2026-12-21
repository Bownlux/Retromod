// Compile-only stub of a NeoForge 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.registries;

import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;

public class RegistryBuilder<T> {
    public RegistryBuilder(ResourceKey<? extends Registry<T>> registryKey) { throw new UnsupportedOperationException(); }
    public Registry<T> create() { throw new UnsupportedOperationException(); }
}
