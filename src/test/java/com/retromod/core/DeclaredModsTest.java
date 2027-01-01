/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/** Which mod ids a jar's metadata names as its own, and which library mods it declares as required. */
class DeclaredModsTest {

    @Test
    @DisplayName("fabric.mod.json: the id and provides are the jar's, every depends key but Minecraft, Java and the loaders is required")
    void fabricModJson() {
        DeclaredMods mods = read("fabric.mod.json", """
                {"schemaVersion": 1, "id": "zoomify", "provides": ["zoom"],
                 "depends": {"minecraft": ">=26.1 <26.2", "yet_another_config_lib_v3": "*", "fabricloader": ">=0.19",
                             "fabric-api": "*", "fabric-resource-loader-v1": "*", "fabric-language-kotlin": "*", "java": ">=25"},
                 "recommends": {"modmenu": "*"}, "suggests": {"sodium": "*"}, "breaks": {"controlify": "<4.0.0-"}}""");

        assertEquals(List.of("zoomify", "zoom"), List.copyOf(mods.ids()));
        assertEquals(List.of("yet_another_config_lib_v3", "fabric-language-kotlin"), List.copyOf(mods.required()),
                "Fabric API's modules are never translated as libraries; a language adapter is a real library mod");
    }

    @Test
    @DisplayName("quilt.mod.json: a string or an object is required, unless it is optional, conditional or one of several")
    void quiltModJson() {
        DeclaredMods mods = read("quilt.mod.json", """
                {"schema_version": 1, "quilt_loader": {"group": "dev.example", "id": "addon",
                  "provides": ["addon_api", {"id": "addon_core"}],
                  "depends": ["quilt_loader", "org.example:corelib", {"id": "configlib", "versions": "*"},
                              {"id": "extras", "optional": true}, {"id": "bridge", "unless": "other"},
                              [{"id": "either_one"}, {"id": "either_two"}], {"id": "quilt_base"}]}}""");

        assertEquals(List.of("addon", "addon_api", "addon_core"), List.copyOf(mods.ids()));
        assertEquals(List.of("corelib", "configlib"), List.copyOf(mods.required()));
    }

    @Test
    @DisplayName("mods.toml: mandatory = true is required, mandatory = false is not, and the loaders never are")
    void forgeModsToml() {
        DeclaredMods mods = read("META-INF/mods.toml", """
                modLoader = "javafml"
                loaderVersion = "[47,)"
                [[mods]]
                modId = "addon"
                description = '''
                A description that spans lines.
                modId = "not_a_mod"
                '''
                [[dependencies.addon]]
                    modId = "forge"
                    mandatory = true
                [[dependencies.addon]]
                    modId = "corelib"
                    mandatory = true # the library
                [[dependencies.addon]]
                    modId = "jei"
                    mandatory = false
                """);

        assertEquals(List.of("addon"), List.copyOf(mods.ids()));
        assertEquals(List.of("corelib"), List.copyOf(mods.required()));
    }

    @Test
    @DisplayName("neoforge.mods.toml: type required and a missing type are required, optional is not, in quoted headers too")
    void neoForgeModsToml() {
        DeclaredMods mods = read("META-INF/neoforge.mods.toml", """
                modLoader = "javafml"
                [[mods]]
                \tmodId = "yet_another_config_lib_v3"
                [["dependencies.yet_another_config_lib_v3"]]
                \tmodId = "neoforge"
                \ttype = "required"
                [[dependencies.yet_another_config_lib_v3]]
                \tmodId = "corelib"
                \ttype = "required"
                [[dependencies.yet_another_config_lib_v3]]
                \tmodId = "untyped"
                [[dependencies.yet_another_config_lib_v3]]
                \tmodId = "jei"
                \ttype = "optional"
                [[dependencies.yet_another_config_lib_v3]]
                \tmodId = "oldfoe"
                \ttype = "incompatible"
                """);

        assertEquals(List.of("yet_another_config_lib_v3"), List.copyOf(mods.ids()));
        assertEquals(List.of("corelib", "untyped"), List.copyOf(mods.required()));
    }

    @Test
    @DisplayName("the inline array form Zoomify writes: its mods and its required YACL are read, its optional Controlify is not")
    void inlineArrayForm() {
        // Zoomify 2.17.2's own neoforge.mods.toml.
        DeclaredMods mods = read("META-INF/neoforge.mods.toml", """
                modLoader = 'klf'
                loaderVersion = '[1,)'
                license = 'LGPL-3.0-or-later'
                issueTrackerURL = 'https://github.com/isXander/Zoomify/issues'
                mods = [{modId = 'zoomify', version = '2.17.2+mc26.1.2', displayName = 'Zoomify', description = 'A zoom mod with inifinte customizability.', logoFile = 'assets/zoomify/zoomify.png', credits = '', authors = 'isXander', displayURL = 'https://github.com/isXander/Zoomify'}]
                dependencies.zoomify = [{modId = 'minecraft', type = 'required', versionRange = '[26.1,26.2)'}, {modId = 'yet_another_config_lib_v3', type = 'required', versionRange = '(,)'}, {modId = 'controlify', type = 'optional', versionRange = '[4.0.0-alpha,)', side = 'CLIENT'}]
                mixins = [{config = 'zoomify.mixins.json'}]
                """);

        assertEquals(List.of("zoomify"), List.copyOf(mods.ids()));
        assertEquals(List.of("yet_another_config_lib_v3"), List.copyOf(mods.required()));
    }

    @Test
    @DisplayName("an inline array may span lines, and sit in a [dependencies] table under the mod's own key")
    void inlineArrayOverSeveralLines() {
        DeclaredMods mods = read("META-INF/neoforge.mods.toml", """
                [dependencies]
                addon = [
                    { modId = "corelib", type = "required", versionRange = "[1,)" }, # the core
                    { modId = "jei", type = "optional" },
                ]
                """);

        assertEquals(List.of("corelib"), List.copyOf(mods.required()));
    }

    @Test
    @DisplayName("a universal jar's fabric.mod.json and neoforge.mods.toml both count")
    void universalJarReadsEveryFile() {
        DeclaredMods mods = DeclaredMods.read(Map.of(
                "fabric.mod.json", bytes("{\"id\": \"zoomify\", \"depends\": {\"yet_another_config_lib_v3\": \"*\"}}"),
                "META-INF/neoforge.mods.toml", bytes("[[mods]]\nmodId = \"zoomify\"\n[[dependencies.zoomify]]\n"
                        + "modId = \"kotlinforforge\"\ntype = \"required\"\n"))::get);

        assertEquals(List.of("zoomify"), List.copyOf(mods.ids()));
        assertEquals(List.of("yet_another_config_lib_v3", "kotlinforforge"), List.copyOf(mods.required()));
    }

    @Test
    @DisplayName("an unexpanded build template is not a mod id, as in the unused toml of Drip Sounds' universal jar")
    void buildTemplatesAreNotModIds() {
        DeclaredMods mods = DeclaredMods.read(Map.of(
                "fabric.mod.json", bytes("{\"id\": \"waterdripsound\", \"depends\": {\"${loader}\": \"*\", \"mru\": \"*\"}}"),
                "META-INF/neoforge.mods.toml", bytes("[[mods]]\nmodId = \"${id}\"\n[[dependencies.${id}]]\n"
                        + "modId = \"${loader}\"\ntype = \"required\"\n[[dependencies.${id}]]\nmodId = \"mru\"\n"
                        + "type = \"required\"\n"))::get);

        assertEquals(List.of("waterdripsound"), List.copyOf(mods.ids()));
        assertEquals(List.of("mru"), List.copyOf(mods.required()));
    }

    @Test
    @DisplayName("a mod of the same jar is not a library it requires, so it is never reported as unread")
    void ownModsAreNotRequiredLibraries() {
        DeclaredMods mods = read("META-INF/mods.toml", """
                [[mods]]
                modId = "core"
                [[mods]]
                modId = "addon"
                [[dependencies.addon]]
                    modId = "core"
                    mandatory = true
                [[dependencies.addon]]
                    modId = "corelib"
                    mandatory = true
                """);

        assertEquals(List.of("core", "addon"), List.copyOf(mods.ids()));
        assertEquals(List.of("corelib"), List.copyOf(mods.required()));
    }

    @Test
    @DisplayName("a long inline array is read in one pass over its lines, not once per line")
    void longInlineArrayReadsInOnePass() {
        // 100,000 comment lines before the one entry. Rescanning the whole array after each joined line overran the limit.
        String toml = "dependencies.addon = [\n" + "# a note\n".repeat(100_000)
                + "{ modId = \"corelib\", type = \"required\" },\n]\n";

        DeclaredMods mods = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> read("META-INF/neoforge.mods.toml", toml));

        assertEquals(List.of("corelib"), List.copyOf(mods.required()));
    }

    @Test
    @DisplayName("a jar held in memory is read like one on disk, and the jars it bundles name their own ids")
    void inMemoryJarAndItsBundledJars(@TempDir Path dir) throws IOException {
        // A Fabric mod that requires corelib and cfg, and bundles corelib and a Forge-style library.
        byte[] corelib = jar(Map.of("fabric.mod.json", "{\"id\": \"corelib\", \"provides\": [\"corelib_api\"]}"));
        byte[] forgeLib = jar(Map.of("META-INF/neoforge.mods.toml", "[[mods]]\nmodId = \"forgelib\"\n"));
        Map<String, Object> entries = new LinkedHashMap<>();
        entries.put("fabric.mod.json", "{\"id\": \"addon\", \"depends\": {\"corelib\": \"*\", \"cfg\": \"*\"}}");
        entries.put("META-INF/jars/corelib.jar", corelib);
        entries.put("META-INF/jarjar/forgelib.jar", forgeLib);
        entries.put("META-INF/jars/deeper/skipped.jar", corelib);
        byte[] addon = jar(entries);
        Path onDisk = Files.write(dir.resolve("addon.jar"), addon);

        assertEquals(List.of("corelib", "cfg"), List.copyOf(DeclaredMods.ofJar(addon).required()));
        assertEquals(List.of("corelib", "corelib_api", "forgelib"), List.copyOf(DeclaredMods.bundledIds(addon)));
        assertEquals(List.of("corelib", "corelib_api", "forgelib"), List.copyOf(DeclaredMods.bundledIds(onDisk)),
                "only jars directly in the bundled-jar folders load with the mod");
    }

    @Test
    @DisplayName("an id with a line break or other odd characters is not a mod id, so it never reads back as more ids")
    void oddIdsAreNotModIds() {
        DeclaredMods mods = read("fabric.mod.json", "{\"id\": \"zoom\", \"provides\": [\"zoom api\"], "
                + "\"depends\": {\"x\\nunread y\": \"*\", \"lib/../x\": \"*\", \"core-lib_2.v\": \"*\"}}");

        assertEquals(List.of("zoom"), List.copyOf(mods.ids()));
        assertEquals(List.of("core-lib_2.v"), List.copyOf(mods.required()), "letters, digits, _, - and . only");
    }

    @Test
    @DisplayName("an escaped quote in an inline mods array keeps the entries after it, so the mod and its library are read")
    void escapedQuoteInInlineModsArray() {
        DeclaredMods mods = read("META-INF/neoforge.mods.toml", """
                mods = [{modId = "a", description = "a 5\\" screen"}]
                dependencies.a = [{modId = "corelib", type = "required"}]
                """);

        assertEquals(List.of("a"), List.copyOf(mods.ids()));
        assertEquals(List.of("corelib"), List.copyOf(mods.required()));
    }

    @Test
    @DisplayName("a bundled jar past the nested archive entry limit is not read through, and the jars before it still count")
    void bundledJarPastTheEntryLimitIsNotReadThrough(@TempDir Path dir) throws IOException {
        // The metadata sits after more entries than Retromod reads from the jars a mod bundles.
        Map<String, Object> crafted = new LinkedHashMap<>();
        for (int i = 0; i <= 100_000; i++) crafted.put("f/" + i, "");
        crafted.put("fabric.mod.json", "{\"id\": \"crafted\"}");
        byte[] craftedJar = jar(crafted);
        Map<String, Object> entries = new LinkedHashMap<>();
        entries.put("fabric.mod.json", "{\"id\": \"addon\"}");
        entries.put("META-INF/jars/first.jar", jar(Map.of("fabric.mod.json", "{\"id\": \"first\"}")));
        entries.put("META-INF/jars/crafted.jar", craftedJar);
        byte[] addon = jar(entries);
        Path onDisk = Files.write(dir.resolve("addon.jar"), addon);

        assertEquals(List.of("first"), List.copyOf(DeclaredMods.bundledIds(addon)));
        assertEquals(List.of("first"), List.copyOf(DeclaredMods.bundledIds(onDisk)));
        assertEquals(DeclaredMods.NONE, DeclaredMods.ofJar(craftedJar), "a jar held in memory has the same limit");
    }

    private static DeclaredMods read(String entry, String text) {
        return DeclaredMods.read(Map.of(entry, bytes(text))::get);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /** A jar in memory holding {@code entries}, each a text or the bytes of a jar. */
    private static byte[] jar(Map<String, ?> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, ?> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue() instanceof byte[] data ? data : bytes((String) entry.getValue()));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
