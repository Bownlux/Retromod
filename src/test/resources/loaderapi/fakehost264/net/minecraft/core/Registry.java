package net.minecraft.core;

import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;

import java.util.Optional;

public interface Registry<T> extends Iterable<T> {
    T getValue(Identifier id);

    Optional<ResourceKey<T>> getResourceKey(T value);

    boolean containsKey(Identifier id);

    static <V, T extends V> T register(Registry<V> registry, Identifier id, T value) {
        ((MappedRegistry<V>) registry).add(id, value);
        return value;
    }
}
