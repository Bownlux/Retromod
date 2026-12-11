// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.registries;

import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;

public class DeferredRegister<T> {
    protected DeferredRegister(ResourceKey<? extends Registry<T>> registryKey, String namespace) { throw new UnsupportedOperationException(); }
    public static <T> DeferredRegister<T> create(ResourceKey<? extends Registry<T>> registryKey, String namespace) {
        throw new UnsupportedOperationException();
    }
    public static <T> DeferredRegister<T> create(Registry<T> registry, String namespace) { throw new UnsupportedOperationException(); }
    public ResourceKey<? extends Registry<T>> getRegistryKey() { throw new UnsupportedOperationException(); }
    public String getNamespace() { throw new UnsupportedOperationException(); }
    public <I extends T> DeferredHolder<T, I> register(String name, Function<Identifier, ? extends I> factory) {
        throw new UnsupportedOperationException();
    }
    public <I extends T> DeferredHolder<T, I> register(String name, Supplier<? extends I> factory) { throw new UnsupportedOperationException(); }
    protected <I extends T> DeferredHolder<T, I> createHolder(ResourceKey<? extends Registry<T>> registryKey, Identifier id) {
        throw new UnsupportedOperationException();
    }
    public void register(net.neoforged.bus.api.IEventBus bus) { throw new UnsupportedOperationException(); }
}
