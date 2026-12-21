/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.saveddata;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Minecraft's SavedDataStorage: data cached by type, made by the type's constructor when absent. */
public final class FakeSavedDataStorage {
    private final Map<FakeSavedDataType<?>, Optional<FakeSavedData>> cache = new LinkedHashMap<>();

    @SuppressWarnings("unchecked")
    public <T extends FakeSavedData> T computeIfAbsent(FakeSavedDataType<T> type) {
        T found = get(type);
        if (found != null) return found;
        T made = type.constructor().get();
        cache.put(type, Optional.of(made));
        return made;
    }

    // As in the game, a miss is cached too.
    @SuppressWarnings("unchecked")
    public <T extends FakeSavedData> T get(FakeSavedDataType<T> type) {
        return (T) cache.computeIfAbsent(type, key -> Optional.empty()).orElse(null);
    }

    public <T extends FakeSavedData> void set(FakeSavedDataType<T> type, T data) {
        cache.put(type, Optional.of(data));
    }

    /** The types the storage holds data under, for tests. */
    public Object[] types() {
        return cache.keySet().toArray();
    }
}
