/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.resources;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #440: Envelope's lost mail plant package rolls {@code minecraft:air} as an empty draw. 1.21.11 and
 * newer refuse an air item, and on 26.3 the failed loot table stopped the world from loading.
 */
class LegacyLootAirEntriesTest {

    @Test
    @DisplayName("an air item entry becomes an empty entry with the same weight, at any depth")
    void airEntryBecomesEmpty() throws IOException {
        assertJson("""
                {"pools":[{"rolls":1,"entries":[
                  {"type":"minecraft:empty","weight":30},
                  {"type":"minecraft:alternatives","children":[{"type":"minecraft:empty","conditions":[]}]},
                  {"type":"minecraft:item","name":"minecraft:fern","weight":5}]}]}""",
                convert("data/envelope/loot_table/packages/lost_mail/plants.json", """
                {"pools":[{"rolls":1,"entries":[
                  {"type":"minecraft:item","name":"minecraft:air","weight":30},
                  {"type":"minecraft:alternatives","children":[{"type":"item","name":"air","conditions":[]}]},
                  {"type":"minecraft:item","name":"minecraft:fern","weight":5}]}]}""", "26.3"));
    }

    @Test
    @DisplayName("a loot table without air, and a file outside loot tables, are left as they are")
    void otherFilesUntouched() throws IOException {
        String fern = """
                {"pools":[{"rolls":1,"entries":[{"type":"minecraft:item","name":"minecraft:fern"}]}]}""";
        assertEquals(fern, convert("data/mod/loot_table/fern.json", fern, "26.3"));
        String recipe = """
                {"type":"minecraft:item","name":"minecraft:air"}""";
        assertEquals(recipe, convert("data/mod/recipe/odd.json", recipe, "26.3"));
        assertEquals(recipe, convert("data/mod/recipe/loot_table_seeds.json", recipe, "26.3"),
                "a file named like a loot table outside the loot table folder");
        assertTrue(LegacyLootAirEntries.isLootTable("data/mod/loot_tables/chests/old.json"), "the folder before 1.21");
        assertFalse(LegacyLootAirEntries.isLootTable("data/mod/loot_table"), "a folder is no table");
    }

    @Test
    @DisplayName("data built for 1.21.11 or newer, or running on a host that still reads air, is left alone")
    void gatedOnSourceAndTarget() {
        LegacyLootAirEntries converter = new LegacyLootAirEntries();
        assertTrue(converter.appliesTo(context("1.21.1", "1.21.11")));
        assertFalse(converter.appliesTo(context("1.21.11", "26.3")));
        assertFalse(converter.appliesTo(context("1.21.1", "1.21.1")));
        assertFalse(converter.appliesTo(context(null, "26.3")));
    }

    private static String convert(String name, String json, String target) throws IOException {
        MapResourceTree tree = new MapResourceTree(Map.of(name, json.getBytes(StandardCharsets.UTF_8)));
        LegacyLootAirEntries converter = new LegacyLootAirEntries();
        MigrationContext context = context("1.21.1", target);
        if (converter.appliesTo(context)) converter.apply(tree, context);
        return new String(tree.read(name), StandardCharsets.UTF_8);
    }

    private static MigrationContext context(String source, String target) {
        return MigrationContext.builder(target).sourceMcVersion(source)
                .targetLoader(MigrationContext.Loader.FABRIC).declaredNamespaces(List.of("envelope")).build()
                .forRun(List.of("envelope", "minecraft"));
    }

    private static void assertJson(String expected, String actual) {
        JsonElement want = JsonParser.parseString(expected);
        assertEquals(want, JsonParser.parseString(actual), actual);
    }
}
