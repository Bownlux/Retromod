// Compile-only stub of a Forge 26.2 host type for src/legacyapi; never packaged.
package net.minecraftforge.registries;

import java.util.function.Supplier;
import net.minecraft.resources.ResourceKey;

public final class RegistryObject<T> implements Supplier<T> {
    private RegistryObject() {}

    public T get() { throw new UnsupportedOperationException(); }

    public ResourceKey<T> getKey() { throw new UnsupportedOperationException(); }
}
