/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.resource;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceCondition;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceConditions;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.flag.FeatureFlag;
import net.minecraft.world.level.ItemLike;

import java.util.Map;
import java.util.function.Consumer;

/** The pre-1.20.5 Fabric API {@code DefaultResourceConditions}: providers that write the conditions 26.x reads. */
public final class LegacyDefaultResourceConditions {

    private LegacyDefaultResourceConditions() {}

    /** Passes when {@code value} fails. */
    public static LegacyConditionJsonProvider not(LegacyConditionJsonProvider value) {
        return provider("not", object -> object.add("value", value.toJson()));
    }

    /** Passes when all of {@code values} pass. */
    public static LegacyConditionJsonProvider and(LegacyConditionJsonProvider... values) {
        return provider("and", object -> object.add("values", conditions(values)));
    }

    /** Passes when any of {@code values} passes. */
    public static LegacyConditionJsonProvider or(LegacyConditionJsonProvider... values) {
        return provider("or", object -> object.add("values", conditions(values)));
    }

    /** Passes when every mod is loaded. */
    public static LegacyConditionJsonProvider allModsLoaded(String... modIds) {
        return provider("all_mods_loaded", object -> object.add("values", strings(modIds)));
    }

    /** Passes when any mod is loaded; 26.x calls this {@code fabric:any_mods_loaded}. */
    public static LegacyConditionJsonProvider anyModLoaded(String... modIds) {
        return provider("any_mods_loaded", object -> object.add("values", strings(modIds)));
    }

    // 26.x has one tag condition that names its registry, where 1.20.1 also had one per registry.

    /** Passes when every block tag has an entry. */
    public static LegacyConditionJsonProvider blockTagsPopulated(TagKey<?>... tags) {
        return tagsPopulated(tags);
    }

    /** Passes when every fluid tag has an entry. */
    public static LegacyConditionJsonProvider fluidTagsPopulated(TagKey<?>... tags) {
        return tagsPopulated(tags);
    }

    /** Passes when every item tag has an entry. */
    public static LegacyConditionJsonProvider itemTagsPopulated(TagKey<?>... tags) {
        return tagsPopulated(tags);
    }

    /** Passes when every tag, all from one registry, has an entry. */
    public static LegacyConditionJsonProvider tagsPopulated(TagKey<?>... tags) {
        if (tags.length == 0) throw new IllegalArgumentException("tagsPopulated needs at least one tag");
        Identifier registry = tags[0].registry().identifier();
        JsonArray values = new JsonArray();
        for (TagKey<?> tag : tags) values.add(tag.location().toString());
        return provider("tags_populated", object -> {
            object.addProperty("registry", registry.toString());
            object.add("values", values);
        });
    }

    /** Passes when every feature flag is on; the host's own condition writes the flags' names. */
    public static LegacyConditionJsonProvider featuresEnabled(FeatureFlag... features) {
        return encoded(ResourceConditions.featuresEnabled(features));
    }

    /** Passes when every item is registered. */
    public static LegacyConditionJsonProvider itemsRegistered(ItemLike... items) {
        JsonArray values = new JsonArray();
        for (ItemLike item : items) values.add(BuiltInRegistries.ITEM.getKey(item.asItem()).toString());
        return registryContains("minecraft:item", values);
    }

    /** Passes when every entry is registered in {@code registry}. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static LegacyConditionJsonProvider registryContains(Registry registry, Object... entries) {
        JsonArray values = new JsonArray();
        for (Object entry : entries) values.add(registry.getKey(entry).toString());
        return registryContains(registry.key().identifier().toString(), values);
    }

    /** Passes when every key, all from one registry, is registered. */
    public static LegacyConditionJsonProvider registryContains(ResourceKey<?>... entries) {
        if (entries.length == 0) throw new IllegalArgumentException("registryContains needs at least one entry");
        JsonArray values = new JsonArray();
        for (ResourceKey<?> entry : entries) values.add(entry.identifier().toString());
        return registryContains(entries[0].registry().toString(), values);
    }

    /** Passes when every id is registered in {@code registry}. */
    public static LegacyConditionJsonProvider registryContains(ResourceKey<?> registry, Identifier... entries) {
        JsonArray values = new JsonArray();
        for (Identifier entry : entries) values.add(entry.toString());
        return registryContains(registry.identifier().toString(), values);
    }

    private static LegacyConditionJsonProvider registryContains(String registry, JsonArray values) {
        return provider("registry_contains", object -> {
            object.addProperty("registry", registry);
            object.add("values", values);
        });
    }

    private static JsonArray conditions(LegacyConditionJsonProvider... values) {
        JsonArray array = new JsonArray();
        for (LegacyConditionJsonProvider value : values) array.add(value.toJson());
        return array;
    }

    private static JsonArray strings(String... values) {
        JsonArray array = new JsonArray();
        for (String value : values) array.add(value);
        return array;
    }

    private static LegacyConditionJsonProvider provider(String path, Consumer<JsonObject> parameters) {
        Identifier id = Identifier.fromNamespaceAndPath("fabric", path);
        return new LegacyConditionJsonProvider() {
            @Override
            public Identifier getConditionId() {
                return id;
            }

            @Override
            public void writeParameters(JsonObject object) {
                parameters.accept(object);
            }
        };
    }

    /** A provider that writes what the host's codec writes for {@code condition}. */
    private static LegacyConditionJsonProvider encoded(ResourceCondition condition) {
        JsonObject json = ResourceCondition.CODEC.encodeStart(JsonOps.INSTANCE, condition)
                .getOrThrow(message -> new JsonParseException("Could not write the resource condition: " + message))
                .getAsJsonObject();
        Identifier id = Identifier.parse(json.get(LegacyResourceConditions.CONDITION_ID_KEY).getAsString());
        return provider(id.getPath(), object -> {
            for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
                if (!entry.getKey().equals(LegacyResourceConditions.CONDITION_ID_KEY)) {
                    object.add(entry.getKey(), entry.getValue().deepCopy());
                }
            }
        });
    }
}
