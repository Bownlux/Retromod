/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.resources;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static com.retromod.resources.ResourceFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/** A Forge 1.20.1 mod's model keys and loader ids, as NeoForge 1.21.1 and 1.21.11 read them, and as Forge keeps them. */
class ForgeModelNamesTest {

    // Penumbra Phantasm's bishop_base shape: lit elements with Forge's per-element data.
    private static final String BISHOP = "assets/oldmod/models/block/bishop_base.json";
    private static final String BISHOP_JSON = "{\"parent\":\"block/block\",\"textures\":{\"0\":\"oldmod:block/bishop\"},"
            + "\"elements\":[{\"from\":[2,0,2],\"to\":[14,2,14],\"forge_data\":{\"block_light\":15,\"sky_light\":15},"
            + "\"faces\":{\"north\":{\"uv\":[0,0,12,2],\"texture\":\"#0\",\"forge_data\":{\"color\":\"0xFFFFFFFF\"}}}}]}";
    private static final String HANDHELD = "assets/oldmod/models/item/staff.json";
    private static final String HANDHELD_JSON = "{\"loader\":\"forge:separate_transforms\",\"base\":{\"parent\":\"oldmod:item/staff_inventory\"},"
            + "\"perspectives\":{\"gui\":{\"parent\":\"oldmod:item/staff_inventory\"}}}";
    private static final String GLOWING = "assets/oldmod/models/item/glowing.json";
    private static final String GLOWING_JSON = "{\"loader\":\"forge:item_layers\",\"textures\":{\"layer0\":\"oldmod:item/glowing\"},"
            + "\"forge_data\":{\"0\":{\"block_light\":15}}}";

    private final ForgeModelNames converter = new ForgeModelNames();

    private static MigrationContext context(String target, MigrationContext.Loader host) {
        return MigrationContext.builder(target).sourceMcVersion("1.20.1").sourceLoader(MigrationContext.Loader.FORGE).targetLoader(host)
                .declaredNamespaces(List.of("oldmod")).build().forRun(List.of("oldmod"));
    }

    private int run(MapResourceTree tree, MigrationContext context) throws IOException {
        return converter.appliesTo(context) ? converter.apply(tree, context) : 0;
    }

    private static JsonObject json(MapResourceTree tree, String name) throws IOException {
        return JsonParser.parseString(text(tree.read(name))).getAsJsonObject();
    }

    private static MapResourceTree models() throws IOException {
        return new MapResourceTree(Map.of(BISHOP, bytes(BISHOP_JSON), HANDHELD, bytes(HANDHELD_JSON), GLOWING, bytes(GLOWING_JSON)));
    }

    @Test
    @DisplayName("NeoForge 1.21.1: element, face and layer data become neoforge_data, and the Forge loaders NeoForge's")
    void neoForge1211() throws IOException {
        MapResourceTree tree = models();
        assertEquals(3, run(tree, context("1.21.1", MigrationContext.Loader.NEOFORGE)));
        JsonObject element = json(tree, BISHOP).getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals(15, element.getAsJsonObject("neoforge_data").get("block_light").getAsInt());
        assertFalse(element.has("forge_data"), "NeoForge refuses the whole model while forge_data is there");
        assertTrue(element.getAsJsonObject("faces").getAsJsonObject("north").has("neoforge_data"));
        assertEquals("neoforge:separate_transforms", json(tree, HANDHELD).get("loader").getAsString());
        JsonObject glowing = json(tree, GLOWING);
        assertEquals("neoforge:item_layers", glowing.get("loader").getAsString());
        assertTrue(glowing.has("neoforge_data"));
        assertEquals(0, run(tree, context("1.21.1", MigrationContext.Loader.NEOFORGE)), "a second run changes nothing");
    }

    @Test
    @DisplayName("NeoForge 1.21.11: the data is renamed, and the item model loaders stay for the item definition step")
    void neoForge12111() throws IOException {
        MapResourceTree tree = models();
        run(tree, context("1.21.11", MigrationContext.Loader.NEOFORGE));
        assertTrue(json(tree, BISHOP).getAsJsonArray("elements").get(0).getAsJsonObject().has("neoforge_data"));
        assertEquals("forge:separate_transforms", json(tree, HANDHELD).get("loader").getAsString());
    }

    @Test
    @DisplayName("Forge hosts and the NeoForge 1.20.1 fork still read Forge's names, so nothing changes there")
    void forgeNamesStay() throws IOException {
        for (MigrationContext context : List.of(context("1.21.1", MigrationContext.Loader.FORGE),
                context("1.20.1", MigrationContext.Loader.NEOFORGE))) {
            MapResourceTree tree = models();
            assertEquals(0, run(tree, context), context.toString());
            assertEquals(BISHOP_JSON, text(tree.read(BISHOP)));
        }
    }

    @Test
    @DisplayName("A model that already has neoforge_data keeps it and drops the old key")
    void newKeyWins() {
        JsonObject element = JsonParser.parseString("{\"forge_data\":{\"block_light\":1},\"neoforge_data\":{\"block_light\":9}}").getAsJsonObject();
        assertTrue(ForgeModelNames.rename(element, true));
        assertEquals(9, element.getAsJsonObject("neoforge_data").get("block_light").getAsInt());
        assertFalse(element.has("forge_data"));
    }
}
