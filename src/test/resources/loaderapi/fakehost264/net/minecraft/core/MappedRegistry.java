package net.minecraft.core;

import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

// Refuses a second entry and any entry once frozen, as 26.4's registries do.
public class MappedRegistry<T> implements DefaultedRegistry<T> {
    private final Map<Identifier, T> values = new LinkedHashMap<>();
    public boolean frozen;

    public void add(Identifier id, T value) {
        if (frozen) throw new IllegalStateException("Registry is already frozen (trying to add key " + id + ")");
        if (values.containsKey(id)) throw new IllegalStateException("Adding duplicate key '" + id + "' to registry");
        values.put(id, value);
    }

    @Override public T getValue(Identifier id) { return values.get(id); }
    @Override public Iterator<T> iterator() { return values.values().iterator(); }
    @Override public boolean containsKey(Identifier id) { return values.containsKey(id); }
    @Override public Optional<ResourceKey<T>> getResourceKey(T value) {
        for (Map.Entry<Identifier, T> entry : values.entrySet()) {
            if (entry.getValue() == value) return Optional.of(new ResourceKey<>(entry.getKey()));
        }
        return Optional.empty();
    }
}
