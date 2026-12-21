/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.fluids;

import java.util.Optional;
import java.util.function.Function;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.neoforge.registries.DeferredHolder;

/** A fluid type holder that builds its type the first time it is asked, since 26.4 has no fluid type registry to fill it. */
final class LegacyFluidTypeHolder<T> extends DeferredHolder<Object, T> {

    private final Identifier id;
    private Function<Identifier, ? extends T> factory;
    private T value;

    LegacyFluidTypeHolder(ResourceKey<? extends Registry<Object>> registry, ResourceKey<Object> key) {
        super(registry, key);
        this.id = key.identifier();
    }

    /** A holder for a type that already exists, such as one read from a host fluid. */
    static <T> LegacyFluidTypeHolder<T> of(ResourceKey<? extends Registry<Object>> registry, Identifier id, T value) {
        LegacyFluidTypeHolder<T> holder = new LegacyFluidTypeHolder<>(registry, ResourceKey.create(registry, id));
        holder.value = value;
        return holder;
    }

    synchronized void factory(Function<Identifier, ? extends T> factory) {
        this.factory = factory;
    }

    @Override
    public synchronized T value() {
        if (value == null) {
            if (factory == null) throw new IllegalStateException("The old fluid type " + id + " was asked for before it was registered");
            value = factory.apply(id);
            // The type learns its id, as the 26.3 registry told it, and joins the stand-in registry.
            if (value instanceof LegacyFluidType type) type.bindId(id);
            LegacyFluidTypes.added(id, value);
        }
        return value;
    }

    @Override
    public T get() {
        return value();
    }

    @Override
    public Optional<T> asOptional() {
        return Optional.of(value());
    }

    @Override
    public boolean isBound() {
        return true;
    }
}
