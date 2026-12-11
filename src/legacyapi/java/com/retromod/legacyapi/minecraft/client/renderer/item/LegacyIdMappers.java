/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.item;

import com.mojang.serialization.MapCodec;
import com.retromod.legacyapi.minecraft.client.renderer.LegacyClientRegistryWrites;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;

/** 26.3's item model, special renderer, item property and item tint id mappers on 26.4, which keeps those types in client registries. */
public final class LegacyIdMappers {

    private static volatile RegistryMapper<MapCodec<?>> itemModels;
    private static volatile RegistryMapper<MapCodec<?>> specialModelRenderers;
    private static volatile RegistryMapper<MapCodec<?>> conditionalProperties;
    private static volatile RegistryMapper<MapCodec<?>> rangeSelectProperties;
    private static volatile RegistryMapper<Object> selectProperties;
    private static volatile RegistryMapper<MapCodec<?>> itemTintSources;

    private LegacyIdMappers() {}

    // Each mapper is made on first read, after the client registries exist, and then shared by every caller.

    /** {@code ItemModels.ID_MAPPER}. */
    public static ExtraCodecs.LateBoundIdMapper<Identifier, MapCodec<?>> itemModels() {
        if (itemModels == null) itemModels = new RegistryMapper<>(BuiltInClientRegistries.ITEM_MODEL_TYPE, "item model type");
        return itemModels;
    }

    /** {@code SpecialModelRenderers.ID_MAPPER}. */
    public static ExtraCodecs.LateBoundIdMapper<Identifier, MapCodec<?>> specialModelRenderers() {
        if (specialModelRenderers == null) {
            specialModelRenderers = new RegistryMapper<>(BuiltInClientRegistries.SPECIAL_MODEL_RENDERER_TYPE,
                    "special model renderer type");
        }
        return specialModelRenderers;
    }

    /** {@code ConditionalItemModelProperties.ID_MAPPER}. */
    public static ExtraCodecs.LateBoundIdMapper<Identifier, MapCodec<?>> conditionalProperties() {
        if (conditionalProperties == null) {
            conditionalProperties = new RegistryMapper<>(BuiltInClientRegistries.CONDITIONAL_ITEM_MODEL_PROPERTY_TYPE,
                    "conditional item model property");
        }
        return conditionalProperties;
    }

    /** {@code RangeSelectItemModelProperties.ID_MAPPER}. */
    public static ExtraCodecs.LateBoundIdMapper<Identifier, MapCodec<?>> rangeSelectProperties() {
        if (rangeSelectProperties == null) {
            rangeSelectProperties = new RegistryMapper<>(BuiltInClientRegistries.RANGE_SELECT_ITEM_MODEL_PROPERTY_TYPE,
                    "range select item model property");
        }
        return rangeSelectProperties;
    }

    /** {@code SelectItemModelProperties.ID_MAPPER}. */
    public static ExtraCodecs.LateBoundIdMapper<Identifier, Object> selectProperties() {
        if (selectProperties == null) {
            selectProperties = new RegistryMapper<>(BuiltInClientRegistries.SELECT_ITEM_MODEL_PROPERTY_TYPE,
                    "select item model property");
        }
        return selectProperties;
    }

    /** {@code ItemTintSources.ID_MAPPER}. */
    public static ExtraCodecs.LateBoundIdMapper<Identifier, MapCodec<?>> itemTintSources() {
        if (itemTintSources == null) {
            itemTintSources = new RegistryMapper<>(BuiltInClientRegistries.ITEM_TINT_SOURCE_TYPE, "item tint source type");
        }
        return itemTintSources;
    }

    /** An old id mapper whose put adds the type to the client registry that replaced it, and whose values read that registry. */
    static final class RegistryMapper<V> extends ExtraCodecs.LateBoundIdMapper<Identifier, V> {
        private final Registry<V> registry;
        private final String what;

        RegistryMapper(Registry<V> registry, String what) {
            this.registry = registry;
            this.what = what;
        }

        @Override
        public ExtraCodecs.LateBoundIdMapper<Identifier, V> put(Identifier id, V value) {
            LegacyClientRegistryWrites.add(registry, id, value, what);
            return this;
        }

        @Override
        public Set<V> values() {
            Set<V> values = new LinkedHashSet<>();
            for (V value : registry) values.add(value);
            return values;
        }
    }
}
