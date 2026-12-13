// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.core;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;

public interface Registry<T> extends Iterable<T>, HolderOwner<T> {
    Optional<HolderSet.Named<T>> get(net.minecraft.tags.TagKey<T> tag);
    T getValue(Identifier id);
    default Optional<T> getOptional(Identifier id) { throw new UnsupportedOperationException(); }
    Identifier getKey(T value);
    Optional<ResourceKey<T>> getResourceKey(T value);
    ResourceKey<? extends Registry<T>> key();
    boolean containsKey(Identifier id);
    Set<Identifier> keySet();
    Set<Map.Entry<ResourceKey<T>, T>> entrySet();
    Optional<Holder.Reference<T>> get(ResourceKey<T> key);
    Optional<Holder.Reference<T>> get(Identifier id);
    int size();
    // IdMap's, which every registry is on the host.
    int getId(T value);
    T byId(int id);
    Holder<T> wrapAsHolder(T value);
    default T getValueOrThrow(ResourceKey<T> key) { throw new UnsupportedOperationException(); }
    // 1.20.5 to 1.21.1 shape, before a registry was its own lookup.
    default HolderLookup.RegistryLookup<T> asLookup() { throw new UnsupportedOperationException(); }
    static <V, T extends V> T register(Registry<V> registry, Identifier id, T value) { throw new UnsupportedOperationException(); }
}
