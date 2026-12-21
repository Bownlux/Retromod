/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.resources;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** An old mod's matching_fluids predicates keep 26.3's meaning on 26.4, which reads them as every state of the fluid. */
class FluidPredicates264MigratorTest {

    private static final String ENTRY = "data/biomesoplenty/worldgen/placed_feature/disk_mud.json";

    @Test
    @DisplayName("Water alone meant its source on 26.3, as Biomes O' Plenty's disks use it, so it gets 26.4's source state")
    void waterAloneIsTheSource() {
        assertEquals(json("{\"type\":\"minecraft:block_predicate_filter\",\"predicate\":{\"type\":\"minecraft:matching_fluids\","
                        + "\"fluids\":\"minecraft:water\",\"state\":{\"source\":\"true\"}}}"),
                migrate("{\"type\":\"minecraft:block_predicate_filter\",\"predicate\":{\"type\":\"minecraft:matching_fluids\","
                        + "\"fluids\":\"minecraft:water\"}}"));
    }

    @Test
    @DisplayName("Water with flowing water meant every water state, which is 26.4's plain water, as vanilla's sugar cane shows")
    void bothFormsAreEveryState() {
        assertEquals(json("{\"type\":\"minecraft:matching_fluids\",\"fluids\":\"minecraft:water\",\"offset\":[1,-1,0]}"),
                migrate("{\"type\":\"minecraft:matching_fluids\",\"fluids\":[\"minecraft:water\",\"minecraft:flowing_water\"],\"offset\":[1,-1,0]}"));
    }

    @Test
    @DisplayName("A flowing form alone matches the flowing states, under its 26.4 source name")
    void flowingAloneIsNotTheSource() {
        assertEquals(json("{\"type\":\"matching_fluids\",\"fluids\":\"minecraft:lava\",\"state\":{\"source\":\"false\"}}"),
                migrate("{\"type\":\"matching_fluids\",\"fluids\":\"flowing_lava\"}"));
    }

    @Test
    @DisplayName("Mixed forms become one predicate per form under any_of, each at the old offset")
    void mixedFormsSplit() {
        assertEquals(json("{\"type\":\"minecraft:any_of\",\"predicates\":["
                        + "{\"type\":\"minecraft:matching_fluids\",\"offset\":[0,-1,0],\"fluids\":\"mymod:oil\"},"
                        + "{\"type\":\"minecraft:matching_fluids\",\"offset\":[0,-1,0],\"fluids\":\"minecraft:water\",\"state\":{\"source\":\"true\"}}]}"),
                migrate("{\"type\":\"minecraft:matching_fluids\",\"offset\":[0,-1,0],\"fluids\":[\"mymod:oil\",\"minecraft:water\"]}"));
    }

    @Test
    @DisplayName("The empty fluid, a tag and a predicate that already names a state stay as written")
    void othersStay() {
        for (String same : new String[] {
                "{\"type\":\"minecraft:matching_fluids\",\"fluids\":\"minecraft:empty\"}",
                "{\"type\":\"minecraft:matching_fluids\",\"fluids\":\"#minecraft:water\"}",
                "{\"type\":\"minecraft:matching_fluids\",\"fluids\":\"minecraft:water\",\"state\":{\"source\":\"true\"}}"}) {
            assertEquals(json(same), migrate(same), same);
        }
    }

    @Test
    @DisplayName("Only a mod built before 26.4 and translated for 26.4 or newer is rewritten")
    void gatedBySourceAndTarget() {
        byte[] old = "{\"type\":\"minecraft:matching_fluids\",\"fluids\":\"minecraft:water\"}".getBytes(StandardCharsets.UTF_8);
        MigrationContext.Loader fabric = MigrationContext.Loader.FABRIC;
        assertEquals(json("{\"type\":\"minecraft:matching_fluids\",\"fluids\":\"minecraft:water\",\"state\":{\"source\":\"true\"}}"),
                JsonParser.parseString(new String(ModDataMigrator.migrate(ENTRY, old, "26.3", "26.4", fabric), StandardCharsets.UTF_8)));
        assertArrayEquals(old, ModDataMigrator.migrate(ENTRY, old, "26.4", "26.4", fabric), "a 26.4 mod means every state");
        assertArrayEquals(old, ModDataMigrator.migrate(ENTRY, old, null, "26.4", fabric), "an unknown source is never old");
        assertArrayEquals(old, ModDataMigrator.migrate(ENTRY, old, "26.2", "26.3", fabric), "26.3 reads the old meaning itself");
    }

    private static JsonElement migrate(String text) {
        return JsonParser.parseString(new String(FluidPredicates264Migrator.migrate(text.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8));
    }

    private static JsonElement json(String text) {
        return JsonParser.parseString(text);
    }
}
