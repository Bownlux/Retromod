/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.resources;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.retromod.util.JsonSecurity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Turns a loot item entry that drops air, an empty roll in 1.21.1, into the empty entry 1.21.11 and newer require. */
final class LegacyLootAirEntries implements ModResourceConverter {

    // 1.21.1 read a loot item through the item registry, which has air; 1.21.11 reads it through
    // Item.CODEC, which refuses air, and a loot table that fails to load stops the world loading.
    // An empty entry rolls the same nothing, so data from any version before is rewritten.
    static final String FIRST_CHECKED_HOST = "1.21.11";

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final long MAX_FILE_BYTES = 16L * 1024 * 1024;
    private static final int MAX_JSON_DEPTH = 256;

    @Override
    public String name() {
        return "loot air entries";
    }

    @Override
    public boolean appliesTo(MigrationContext context) {
        return context.targetAtLeast(FIRST_CHECKED_HOST) && context.sourceBefore(FIRST_CHECKED_HOST);
    }

    @Override
    public int apply(ResourceTree tree, MigrationContext context) throws IOException {
        int changed = 0;
        for (String name : tree.names()) {
            String path = ModDataMigrator.dataPath(name);
            if (!isLootTable(path)) continue;
            String text = new String(tree.read(name, MAX_FILE_BYTES), StandardCharsets.UTF_8);
            if (!text.contains("air")) continue;
            JsonElement root = parse(text);
            // A malformed file is left for the steps after this one.
            if (root == null || !emptyAirEntries(root)) continue;
            tree.write(name, GSON.toJson(root).getBytes(StandardCharsets.UTF_8));
            changed++;
        }
        return changed;
    }

    /** Whether {@code path} is in a namespace's {@code loot_table/} folder, or the {@code loot_tables/} one before 1.21. */
    static boolean isLootTable(String path) {
        String[] parts = path.split("/", 4);
        return parts.length == 4 && parts[0].equals("data") && parts[3].endsWith(".json")
                && (parts[2].equals("loot_table") || parts[2].equals("loot_tables"));
    }

    private static JsonElement parse(String text) {
        try {
            JsonSecurity.validate(text, MAX_FILE_BYTES, MAX_JSON_DEPTH, "Loot table JSON");
            return JsonParser.parseString(text);
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
    }

    /** Rewrites every item entry naming air, at any depth, and says whether one changed. */
    static boolean emptyAirEntries(JsonElement element) {
        boolean changed = false;
        if (element instanceof JsonArray array) {
            for (JsonElement item : array) changed |= emptyAirEntries(item);
            return changed;
        }
        if (!(element instanceof JsonObject object)) return false;
        for (JsonElement child : object.asMap().values()) changed |= emptyAirEntries(child);
        if (isId(object.get("type"), "item") && isId(object.get("name"), "air")) {
            // Weight, quality, conditions and functions keep their meaning on the empty entry.
            object.addProperty("type", "minecraft:empty");
            object.remove("name");
            changed = true;
        }
        return changed;
    }

    private static boolean isId(JsonElement value, String path) {
        if (!(value instanceof JsonPrimitive primitive) || !primitive.isString()) return false;
        String id = primitive.getAsString();
        return id.equals(path) || id.equals("minecraft:" + path);
    }
}
