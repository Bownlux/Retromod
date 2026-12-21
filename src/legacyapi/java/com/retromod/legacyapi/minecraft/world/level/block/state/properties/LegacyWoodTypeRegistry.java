/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.level.block.state.properties;

import com.mojang.serialization.Codec;
import com.retromod.legacyapi.forge.LegacySharedSlots;
import net.minecraft.world.level.block.state.properties.WoodType;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** 26.3's WoodType registry, values() and CODEC on 26.4, which keeps no list of wood types; it links only on 26.4 and newer. */
public final class LegacyWoodTypeRegistry {

    // 26.3's own wood types in its order; 26.4 still has each one under the same name.
    private static final List<WoodType> VANILLA = List.of(WoodType.OAK, WoodType.SPRUCE, WoodType.BIRCH, WoodType.ACACIA,
            WoodType.CHERRY, WoodType.JUNGLE, WoodType.DARK_OAK, WoodType.PALE_OAK, WoodType.POPLAR, WoodType.CRIMSON,
            WoodType.WARPED, WoodType.MANGROVE, WoodType.BAMBOO);
    // The types mods registered, shared by every mod's copy of this class as 26.3's one registry was.
    private static final Map<String, WoodType> REGISTERED = shared();
    private static final Codec<WoodType> CODEC = Codec.stringResolver(WoodType::name, LegacyWoodTypeRegistry::byName);

    private LegacyWoodTypeRegistry() {}

    /** {@code WoodType.register(type)}: 26.4 keeps no registry, so the type joins the shared one and comes back unchanged. */
    public static WoodType register(WoodType type) {
        REGISTERED.put(type.name(), type);
        return type;
    }

    /** {@code WoodType.values()}: vanilla's types, then every registered one, one per name as 26.3 kept them. */
    public static Stream<WoodType> values() {
        Map<String, WoodType> all = new LinkedHashMap<>();
        for (WoodType type : VANILLA) all.put(type.name(), type);
        synchronized (REGISTERED) {
            all.putAll(REGISTERED);
        }
        return all.values().stream();
    }

    /** A read of {@code WoodType.TYPES}: every type by its name, vanilla's first, as a copy that reading code can keep. */
    public static Map<String, WoodType> types() {
        Map<String, WoodType> all = new LinkedHashMap<>();
        values().forEach(type -> all.put(type.name(), type));
        return all;
    }

    /** {@code WoodType.CODEC}: a type by its name, as 26.3 wrote it. */
    public static Codec<WoodType> codec() {
        return CODEC;
    }

    private static WoodType byName(String name) {
        WoodType registered = REGISTERED.get(name);
        if (registered != null) return registered;
        for (WoodType type : VANILLA) {
            if (type.name().equals(name)) return type;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, WoodType> shared() {
        return LegacySharedSlots.get("minecraft.wood_types", 1, Map.class,
                () -> Collections.synchronizedMap(new LinkedHashMap<>()));
    }
}
