/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.core.component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;

/** DataComponentPatch.get(type), which 26.1 replaced with a lookup over a prototype, and entrySet(), which 26.3 removed. */
public final class LegacyComponentPatches {

    private LegacyComponentPatches() {}

    /** Null when the patch leaves the component alone, empty when it removes it, else the value it sets. */
    public static Optional<?> get(Object patch, DataComponentType<?> type) {
        DataComponentPatch.SplitResult split = ((DataComponentPatch) patch).split();
        if (split.removed().contains(type)) return Optional.empty();
        Object value = split.added().get(type);
        return value == null ? null : Optional.of(value);
    }

    /** {@code patch.entrySet()}: each set component with its value, then each removed one with an empty value. */
    public static Set<Map.Entry<DataComponentType<?>, Optional<?>>> entrySet(DataComponentPatch patch) {
        // 26.3 keeps a removal as a marker value in the patch; the split hands set and removed components back apart.
        DataComponentPatch.SplitResult split = patch.split();
        DataComponentMap added = split.added();
        Map<DataComponentType<?>, Optional<?>> entries = new LinkedHashMap<>();
        for (DataComponentType<?> type : added.keySet()) entries.put(type, Optional.ofNullable(added.get(type)));
        for (DataComponentType<?> type : split.removed()) entries.put(type, Optional.empty());
        // A patch never changes, so a copy that refuses writes serves.
        return Collections.unmodifiableSet(entries.entrySet());
    }
}
