/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.registries;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;

import java.util.Optional;

/** Built-in registry calls 26.4 removed, answered by the registry's own members. */
public final class LegacyBuiltInRegistries {

    private LegacyBuiltInRegistries() {}

    /** {@code BuiltInRegistries.acquireBootstrapRegistrationLookup(registry)}: the registration lookup, or a read-only one once the registry froze. */
    public static <T> HolderGetter<T> acquireBootstrapRegistrationLookup(Registry<T> registry) {
        // Like the removed call, a registry that takes no registrations fails the cast.
        WritableRegistry<T> writable = (WritableRegistry<T>) registry;
        try {
            return writable.createRegistrationLookup();
        } catch (IllegalStateException frozen) {
            // A frozen registry refuses before it makes a lookup. 26.4 runs some code that used to run during
            // bootstrap, such as the shears' tool rules, at data load after the freeze, and mixins there call this.
            return new FrozenLookup<>(registry);
        }
    }

    /** What a caller after the freeze gets: the registry's own holders, and its tags by key. */
    private static final class FrozenLookup<T> implements HolderGetter<T> {

        private final Registry<T> registry;

        FrozenLookup(Registry<T> registry) {
            this.registry = registry;
        }

        @Override
        public Optional<Holder.Reference<T>> get(ResourceKey<T> key) {
            return registry.get(key);
        }

        @Override
        public Optional<HolderSet.Named<T>> get(TagKey<T> tag) {
            // The registration lookup never answered empty. A tag the registry has no set for yet still tests
            // membership by key, so a tool rule on it matches once tags load.
            return Optional.of(registry.get(tag).orElseGet(() -> HolderSet.emptyNamed(registry, tag)));
        }
    }
}
