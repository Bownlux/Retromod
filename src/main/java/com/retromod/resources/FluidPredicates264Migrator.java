/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.resources;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.retromod.core.RetromodVersion;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Keeps an old mod's matching_fluids block predicates meaning what they did on 26.3, where 26.4 reads them as every state. */
public final class FluidPredicates264Migrator {

    static final String FIRST_HOST = "26.4";
    private static final String TYPE = "minecraft:matching_fluids";
    // 26.4 folded the vanilla flowing fluids into their sources, with a source property on the state.
    private static final Map<String, String> FLOWING = Map.of(
            "minecraft:flowing_water", "minecraft:water",
            "minecraft:flowing_lava", "minecraft:lava");

    private FluidPredicates264Migrator() {}

    /** Only for a mod known to be built before 26.4, since a 26.4 mod writes the same shape and means every state. */
    static boolean appliesTo(String sourceMcVersion, String targetMcVersion, String entryName) {
        return sourceMcVersion != null && targetMcVersion != null
                && RetromodVersion.compareMcVersions(sourceMcVersion, FIRST_HOST) < 0
                && RetromodVersion.compareMcVersions(targetMcVersion, FIRST_HOST) >= 0
                && Worldgen26_3Migrator.isWorldgen(entryName);
    }

    /** The JSON with every old fluid predicate rewritten, or the same array when there is none. */
    static byte[] migrate(byte[] json) {
        String text = new String(json, StandardCharsets.UTF_8);
        if (!text.contains("matching_fluids")) return json;
        JsonElement before;
        try {
            before = JsonParser.parseString(text);
        } catch (RuntimeException unparsable) {
            return json;
        }
        JsonElement after = migrate(before);
        if (after.equals(before)) return json;
        return new GsonBuilder().disableHtmlEscaping().create().toJson(after).getBytes(StandardCharsets.UTF_8);
    }

    static JsonElement migrate(JsonElement element) {
        if (element instanceof JsonArray array) {
            JsonArray out = new JsonArray();
            for (JsonElement item : array) out.add(migrate(item));
            return out;
        }
        if (!(element instanceof JsonObject object)) return element;
        if (isOldFluidPredicate(object)) return rewrite(object);
        JsonObject out = new JsonObject();
        for (Map.Entry<String, JsonElement> field : object.entrySet()) out.add(field.getKey(), migrate(field.getValue()));
        return out;
    }

    // A predicate that already names a state is in 26.4's shape.
    private static boolean isOldFluidPredicate(JsonObject object) {
        return object.has("type") && object.get("type").isJsonPrimitive()
                && TYPE.equals(namespaced(object.get("type").getAsString())) && !object.has("state");
    }

    private static JsonElement rewrite(JsonObject predicate) {
        List<String> ids = ids(predicate.get("fluids"));
        // A tag held both forms on 26.3, which every state matches on 26.4 too; anything unreadable stays as written.
        if (ids == null) return predicate;
        List<String> sourceOnly = new ArrayList<>(), flowingOnly = new ArrayList<>(), every = new ArrayList<>();
        for (String id : ids) {
            String fluid = namespaced(id);
            String source = FLOWING.get(fluid);
            if (source != null) flowingOnly.add(source);
            else if (FLOWING.containsValue(fluid)) sourceOnly.add(fluid);
            // The empty fluid and a mod's fluid keep every state: neither is known to have the source property.
            else every.add(fluid);
        }
        // A fluid listed with its flowing form matched every state of it.
        for (String both : new ArrayList<>(sourceOnly)) {
            if (flowingOnly.remove(both)) {
                sourceOnly.remove(both);
                every.add(both);
            }
        }
        List<JsonObject> parts = new ArrayList<>();
        if (!every.isEmpty()) parts.add(part(predicate, every, null));
        if (!sourceOnly.isEmpty()) parts.add(part(predicate, sourceOnly, "true"));
        if (!flowingOnly.isEmpty()) parts.add(part(predicate, flowingOnly, "false"));
        if (parts.size() == 1) return parts.get(0);
        JsonObject anyOf = new JsonObject();
        anyOf.addProperty("type", "minecraft:any_of");
        JsonArray predicates = new JsonArray();
        parts.forEach(predicates::add);
        anyOf.add("predicates", predicates);
        return anyOf;
    }

    // The fluid ids of a single id or a list, or null for a tag or another shape.
    private static List<String> ids(JsonElement fluids) {
        List<String> ids = new ArrayList<>();
        if (fluids != null && fluids.isJsonPrimitive() && fluids.getAsJsonPrimitive().isString()) {
            if (fluids.getAsString().startsWith("#")) return null;
            ids.add(fluids.getAsString());
            return ids;
        }
        if (!(fluids instanceof JsonArray array) || array.isEmpty()) return null;
        for (JsonElement item : array) {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) return null;
            ids.add(item.getAsString());
        }
        return ids;
    }

    // One predicate over the same offset, and the source property when only one form was named.
    private static JsonObject part(JsonObject old, List<String> fluids, String source) {
        JsonObject out = new JsonObject();
        for (Map.Entry<String, JsonElement> field : old.entrySet()) {
            if (!field.getKey().equals("fluids")) out.add(field.getKey(), field.getValue().deepCopy());
        }
        if (fluids.size() == 1) {
            out.addProperty("fluids", fluids.get(0));
        } else {
            JsonArray list = new JsonArray();
            fluids.forEach(list::add);
            out.add("fluids", list);
        }
        if (source != null) {
            JsonObject state = new JsonObject();
            state.addProperty("source", source);
            out.add("state", state);
        }
        return out;
    }

    private static String namespaced(String id) {
        return id.indexOf(':') < 0 ? "minecraft:" + id : id;
    }
}
