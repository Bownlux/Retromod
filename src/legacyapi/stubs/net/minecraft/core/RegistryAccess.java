// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.core;

import java.util.Optional;
import net.minecraft.resources.ResourceKey;

public interface RegistryAccess extends HolderLookup.Provider {
    <E> Optional<Registry<E>> lookup(ResourceKey<? extends Registry<? extends E>> key);

    interface Frozen extends RegistryAccess {}
    Frozen EMPTY = null;
    class ImmutableRegistryAccess implements RegistryAccess {
        public ImmutableRegistryAccess(java.util.List<? extends Registry<?>> registries) { throw new UnsupportedOperationException(); }
        public <E> Optional<Registry<E>> lookup(ResourceKey<? extends Registry<? extends E>> key) { throw new UnsupportedOperationException(); }
    }
    static Frozen fromRegistryOfRegistries(Registry<? extends Registry<?>> registries) { throw new UnsupportedOperationException(); }
}
