// Compile-only stub of a 26.1 to 26.4 host type for src/legacyapi; never packaged.
// On the host it is a WritableRegistry; the stub leaves that out, and callers cast to Registry.
package net.minecraft.core;

import com.mojang.serialization.Lifecycle;
import net.minecraft.resources.ResourceKey;

public class MappedRegistry<T> {
    public MappedRegistry(ResourceKey<? extends Registry<T>> key, Lifecycle lifecycle, boolean intrusiveHolders) {
        throw new UnsupportedOperationException();
    }
}
