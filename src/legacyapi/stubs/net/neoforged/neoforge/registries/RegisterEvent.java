// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.registries;

import java.util.function.Supplier;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.Event;

public class RegisterEvent extends Event {
    public ResourceKey<? extends Registry<?>> getRegistryKey() { throw new UnsupportedOperationException(); }
    public <T> void register(ResourceKey<? extends Registry<T>> registryKey, Identifier name, Supplier<T> valueSupplier) {
        throw new UnsupportedOperationException();
    }
}
