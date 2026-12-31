// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.registries;

import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;

// On the host it extends Holder.Reference, as here.
public class DeferredHolder<R, T extends R> extends Holder.Reference<R> implements Supplier<T> {
    protected DeferredHolder(ResourceKey<? extends Registry<R>> registryKey, ResourceKey<R> key) { super(null, null, null, null); throw new UnsupportedOperationException(); }
    public static <R, T extends R> DeferredHolder<R, T> create(ResourceKey<? extends Registry<R>> registryKey, Identifier id) {
        throw new UnsupportedOperationException();
    }
    @Override public T value() { throw new UnsupportedOperationException(); }
    public T get() { throw new UnsupportedOperationException(); }
    public Optional<T> asOptional() { throw new UnsupportedOperationException(); }
    public Identifier getId() { throw new UnsupportedOperationException(); }
    public boolean isBound() { throw new UnsupportedOperationException(); }
}
