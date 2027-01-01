/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A mods toml's mods and dependency entries, read from the [[table]] form and the inline array form alike. */
class ModsTomlEntriesTest {

    /** Zoomify 2.17.2's own neoforge.mods.toml. */
    static final String ZOOMIFY = """
            modLoader = 'klf'
            loaderVersion = '[1,)'
            license = 'LGPL-3.0-or-later'
            issueTrackerURL = 'https://github.com/isXander/Zoomify/issues'
            mods = [{modId = 'zoomify', version = '2.17.2+mc26.1.2', displayName = 'Zoomify', description = 'A zoom mod with inifinte customizability.', logoFile = 'assets/zoomify/zoomify.png', credits = '', authors = 'isXander', displayURL = 'https://github.com/isXander/Zoomify'}]
            dependencies.zoomify = [{modId = 'minecraft', type = 'required', versionRange = '[26.1,26.2)'}, {modId = 'yet_another_config_lib_v3', type = 'required', versionRange = '(,)'}, {modId = 'controlify', type = 'optional', versionRange = '[4.0.0-alpha,)', side = 'CLIENT'}]
            mixins = [{config = 'zoomify.mixins.json'}]
            """;

    @Test
    @DisplayName("Zoomify's one-line arrays give its mod and each dependency, with where each value is written")
    void oneLineArrays() {
        List<ModsTomlEntries.Entry> mods = ModsTomlEntries.inlineMods(ZOOMIFY);
        List<ModsTomlEntries.Entry> dependencies = ModsTomlEntries.inlineDependencies(ZOOMIFY);

        assertEquals(1, mods.size());
        assertEquals("zoomify", mods.get(0).get("modId"));
        assertEquals("2.17.2+mc26.1.2", mods.get(0).get("version"));
        assertEquals(List.of("minecraft", "yet_another_config_lib_v3", "controlify"),
                dependencies.stream().map(entry -> entry.get("modId")).toList());
        assertEquals("dependencies.zoomify", dependencies.get(0).array());
        ModsTomlEntries.Value range = dependencies.get(0).values().get("versionRange");
        assertEquals("[26.1,26.2)", range.text());
        assertEquals("'[26.1,26.2)'", ZOOMIFY.substring(range.start(), range.end()),
                "the span covers the value as written, quotes included");
        assertEquals("CLIENT", dependencies.get(2).get("side"));
    }

    @Test
    @DisplayName("a multi-line array under [dependencies] with a quoted key, comments, and a trailing comma")
    void multiLineArrayUnderDependenciesTable() {
        // The shape Repurposed Structures 7.8.5 writes, with a comment and a mandatory-only entry added.
        String toml = """
                [[mods]]
                    modId="repurposed_structures"
                    description='''Adds more [[dependencies.fake]] variations'''

                [dependencies]
                "repurposed_structures" = [
                    # the loader first
                    { modId = "neoforge", type = "required", versionRange = "[26.3.0.37-beta,)", ordering = "NONE", side = "BOTH" },
                    { modId = "minecraft", type = "required", versionRange = "[26.3,)" }, # the game
                    { modId = "jei", mandatory = true },
                ]
                """;

        List<ModsTomlEntries.Entry> entries = ModsTomlEntries.read(toml);

        assertEquals(List.of("mods", "dependencies.repurposed_structures", "dependencies.repurposed_structures",
                "dependencies.repurposed_structures"), entries.stream().map(ModsTomlEntries.Entry::array).toList());
        assertFalse(entries.get(0).inline(), "a [[mods]] table is the table form");
        assertTrue(entries.get(1).inline());
        assertEquals("[26.3.0.37-beta,)", entries.get(1).get("versionRange"));
        assertEquals("true", entries.get(3).get("mandatory"));
        assertEquals('"', entries.get(3).quote(), "a value added to the entry takes its modId's quote");
        assertEquals("}", toml.substring(entries.get(3).end() - 1, entries.get(3).end()));
    }

    @Test
    @DisplayName("an escaped quote inside a basic string does not end it, so the braces after it still count")
    void escapedQuoteStaysInsideTheString() {
        String toml = "dependencies.x = [{modId = \"say \\\"}]\\\"\", type = \"optional\"}, {modId = \"minecraft\"}]\n";

        List<ModsTomlEntries.Entry> entries = ModsTomlEntries.inlineDependencies(toml);

        assertEquals(2, entries.size());
        assertEquals("optional", entries.get(0).get("type"));
        assertEquals("minecraft", entries.get(1).get("modId"));
    }

    @Test
    @DisplayName("edits rewrite only their own spans, so the rest of each line stays as written")
    void editsKeepTheRestOfTheLine() {
        ModsTomlEntries.Entry minecraft = ModsTomlEntries.inlineDependencies(ZOOMIFY).get(0);
        ModsTomlEntries.Value range = minecraft.values().get("versionRange");
        int after = minecraft.afterLastValue();

        String edited = ModsTomlEntries.apply(ZOOMIFY, List.of(
                new ModsTomlEntries.Edit(range.start(), range.end(), range.quoted("[26.4.1,)")),
                new ModsTomlEntries.Edit(after, after, ", side = 'BOTH'")));

        assertTrue(edited.contains("{modId = 'minecraft', type = 'required', versionRange = '[26.4.1,)', side = 'BOTH'}, "
                + "{modId = 'yet_another_config_lib_v3'"), edited);
        assertEquals(ZOOMIFY.lines().filter(line -> !line.startsWith("dependencies.")).toList(),
                edited.lines().filter(line -> !line.startsWith("dependencies.")).toList(), "other lines are untouched");
    }

    @Test
    @DisplayName("a header line with a long run of blanks is read in one pass, and quoted headers and comments still count")
    void longHeaderLinesReadInOnePass() {
        // 1,600 blanks took 2.2 seconds with the old header pattern, and the time grew with the cube of the length.
        String blanks = " ".repeat(20_000);
        String toml = "[" + blanks + "x\n[[" + blanks + "x\n[a" + "] ".repeat(20_000) + "x\n"
                + "[[\"dependencies.mod\"]] # the mod's\nmodId = \"corelib\"\n"
                + "[[" + blanks + "mods" + blanks + "]]\nmodId = \"mod\"\n";

        List<ModsTomlEntries.Entry> entries = assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> ModsTomlEntries.read(toml));

        assertEquals(2, entries.size(), "a bracket followed by more than blanks and a comment starts no header");
        assertEquals("dependencies.mod", entries.get(0).array());
        assertEquals("corelib", entries.get(0).get("modId"));
        assertEquals("mods", entries.get(1).array());
        assertEquals("mod", entries.get(1).get("modId"));
    }

    @Test
    @DisplayName("a header keeps its name as written, and splits it into keys at dots outside quotes")
    void headerKeys() {
        ModsTomlEntries.Header quotedWhole = ModsTomlEntries.header("[[\"dependencies.mod\"]] # one key");
        ModsTomlEntries.Header quotedLast = ModsTomlEntries.header("[[ dependencies . 'mod.core' ]]");

        assertEquals("dependencies.mod", quotedWhole.name(), "the entry reader keeps the author's meaning");
        assertEquals(List.of("dependencies.mod"), quotedWhole.keys(), "a TOML reader sees one key");
        assertTrue(quotedWhole.arrayTable());
        assertEquals(List.of("dependencies", "mod.core"), quotedLast.keys());
        assertEquals(List.of("mods"), ModsTomlEntries.header("[mods]").keys());
    }

    @Test
    @DisplayName("the table form keeps its keys per entry, whichever order they are written in")
    void tableFormEntries() {
        String toml = "[[dependencies.mod]]\r\nversionRange = '[1.20.1,1.21)' # old\r\nmodId = 'minecraft'\r\n"
                + "[[mixins]]\r\nconfig = 'mod.mixins.json'\r\n";

        List<ModsTomlEntries.Entry> entries = ModsTomlEntries.read(toml);

        assertEquals(1, entries.size());
        assertEquals(Map.of("versionRange", "[1.20.1,1.21)", "modId", "minecraft"), entries.get(0).texts());
    }
}
