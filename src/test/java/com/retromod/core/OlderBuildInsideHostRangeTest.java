/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.embedder.ModVersionInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;

import static com.retromod.core.ReleaseNameJars.GONE_CLASS;
import static com.retromod.core.ReleaseNameJars.GONE_METHOD;
import static com.retromod.core.ReleaseNameJars.NEW_CLASS;
import static com.retromod.core.ReleaseNameJars.SHARED_CLASS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A 26.3 build whose declared range reaches 26.4 is translated from 26.3 on a 26.4 host; a 26.4 build stays as it is. */
class OlderBuildInsideHostRangeTest {

    /** A class 26.2 had, 26.3 moved to renderpearl and 26.4 moved back. */
    private static final String VERTEX_FORMAT = "com/mojang/blaze3d/vertex/VertexFormat";
    private static final String PROBE = "testmod/Probe";
    private static final String PROBE_MOVED = "testmod/ProbeMoved";

    @TempDir
    Path tmp;

    private String savedHost;

    @BeforeEach
    void saveHost() {
        savedHost = RetromodVersion.TARGET_MC_VERSION;
        RetromodVersion.TARGET_MC_VERSION = "26.4";
    }

    @AfterEach
    void restoreHost() {
        RetromodVersion.TARGET_MC_VERSION = savedHost;
    }

    @Test
    @DisplayName("a [26.3,26.4] jar naming 26.3's RenderPipelines is read as 26.3 and translated")
    void particleRainShapeIsTranslatedFrom263() throws IOException {
        Path jar = neo("particlerain.jar", "[26.3,26.4]", GONE_CLASS);
        ModVersionInfo info = new ModVersionDetector().detectVersion(jar);
        assertEquals("26.3", info.targetMcVersion());
        assertTrue(info.needsTransformation("26.4"));
        assertEquals("26.3", ModVersionDetector.metadataOnly().preferring("neoforge").detectVersion(jar).targetMcVersion(),
                "the in-place discovery pass reads the same version");
    }

    @Test
    @DisplayName("ranges that reach past 26.4 from below read the same way: (26.2,27), [26.3-alpha.1, 27), [26.3,99.99.99)")
    void otherFiniteShapesReadAs263() throws IOException {
        assertEquals("26.3", detect(neo("clientsort.jar", "(26.2,27)", GONE_CLASS)));
        assertEquals("26.3", detect(neo("mcwifipnp.jar", "[26.3-alpha.1, 27)", GONE_CLASS)));
        assertEquals("26.3", detect(neo("cwb.jar", "[26.3,99.99.99)", GONE_CLASS)));
    }

    @Test
    @DisplayName("Spawn Animations' [1.20.5,26.4.9] with Commands.getDispatcher() is read as 26.3")
    void wideRangeWithGoneMemberIsTranslatedFrom263() throws IOException {
        Path jar = neo("spawnanimations.jar", "[1.20.5,26.4.9]", GONE_METHOD);
        assertEquals("26.3", detect(jar));
        assertEquals("26.3", ModVersionDetector.olderBuildInsideRange(jar, "[1.20.5,26.4.9]", "26.4"),
                "ForgeModTransformer translates from the same version");
    }

    @Test
    @DisplayName("a lower bound newer than 26.3 on its line is kept")
    void newerPatchOnPreviousLineIsKept() throws IOException {
        Path jar = neo("patch.jar", "[26.3.1,26.4]", GONE_CLASS);
        assertEquals("26.3.1", detect(jar));
    }

    @Test
    @DisplayName("a real 26.4 build declaring [26.3,26.4] stays untranslated")
    void real264BuildStaysNative() throws IOException {
        assertEquals("26.4", detect(neo("gamma.jar", "[26.3,26.4]", SHARED_CLASS)));
        ModVersionInfo info = new ModVersionDetector().detectVersion(neo("gamma-new.jar", "[26.3,26.4]", NEW_CLASS));
        assertEquals("26.4", info.targetMcVersion());
        assertFalse(info.needsTransformation("26.4"));
    }

    @Test
    @DisplayName("a jar with code for 26.4 beside code for older versions is not a 26.3 build")
    void multiVersionJarStaysNative() throws IOException {
        Map<String, String[]> classes = new LinkedHashMap<>();
        classes.put("mod/pre264/Pre264VersionCompat", new String[] {GONE_CLASS});
        classes.put("mod/v26_4/Mc26_4VersionCompat", new String[] {NEW_CLASS});
        Path jar = ReleaseNameJars.neoForgeMod(tmp.resolve("emotecraft.jar"), "[26.1,26.4]",
                ReleaseNameJars.classes(classes));
        assertEquals("26.4", detect(jar));
    }

    @Test
    @DisplayName("on a 26.3 host the same jar stays its own, as before")
    void host263IsUnchanged() throws IOException {
        Path jar = neo("particlerain-263.jar", "[26.3,26.4]", GONE_CLASS);
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        ModVersionInfo info = new ModVersionDetector().detectVersion(jar);
        assertEquals("26.3", info.targetMcVersion());
        assertFalse(info.needsTransformation("26.3"));
    }

    @Test
    @DisplayName("an open range keeps its lower bound whatever the classes name")
    void openRangeIsUnchanged() throws IOException {
        assertEquals("26.3", detect(neo("open-old.jar", "[26.3,)", GONE_CLASS)));
        assertEquals("26.3", detect(neo("open-new.jar", "[26.3,)", NEW_CLASS)));
        assertNull(ModVersionDetector.olderBuildInsideRange(neo("open.jar", "[26.3,)", GONE_CLASS), "[26.3,)", "26.4"));
    }

    @Test
    @DisplayName("Fabric >=26.3 <27 follows the classes: 26.3 names translate from 26.3, 26.4 names stay native")
    void fabricFiniteRangeFollowsTheClasses() throws IOException {
        assertEquals("26.3", detect(fabric("carryon-old.jar", "\">=26.3 <27\"", GONE_CLASS)));
        assertEquals("26.4", detect(fabric("carryon-new.jar", "\">=26.3 <27\"", NEW_CLASS)));
        assertEquals("26.3", detect(fabric("carryon-plain.jar", "\">=26.3 <27\"", SHARED_CLASS)),
                "without evidence a Fabric range keeps its lower bound, as before");
        assertEquals("26.3", detect(fabric("mcwifipnp.jar", "\">=26.3-alpha.1 <27\"", GONE_CLASS)),
                "a pre-release lower bound on 26.3's line reads as 26.3");
        assertEquals("26.4", detect(fabric("list-new.jar", "[\"~26.2\", \">=26.3 <27\"]", NEW_CLASS)),
                "a list entry from 26.3 past the host follows the classes too");
    }

    @Test
    @DisplayName("Fabric ranges that start below 26.3 keep their lower bound whatever the classes name")
    void fabricOlderLowerBoundIsKept() throws IOException {
        assertEquals("1.17", detect(fabric("spawn-fabric.jar", "\">=1.17 <=26.4.9\"", GONE_METHOD)));
        assertEquals("26.2", detect(fabric("explosive.jar", "\">=26.2 <27\"", GONE_METHOD)),
                "a 26.2 build keeps its 26.2 to 26.3 steps");
        assertEquals("26.2", detect(fabric("render262.jar", "\">=26.2 <27\"", GONE_METHOD, VERTEX_FORMAT)),
                "26.4 brought back blaze3d's VertexFormat from 26.2, so naming it is no proof of a 26.4 build");
        assertEquals("26.2", detect(fabric("clientsort-fabric.jar", "\">26.2 <27\"", GONE_CLASS)));
    }

    @Test
    @DisplayName("Fabric constraints that start at 26.4 stay native, as the Fabric transformers treat them")
    void fabricConstraintsFromTheHostStayNative() throws IOException {
        assertEquals("26.4", detect(fabric("tilde264.jar", "\"~26.4\"", GONE_CLASS)));
        assertEquals("26.4", detect(fabric("equals264.jar", "\"=26.4\"", GONE_CLASS)));
        assertEquals("26.4", detect(fabric("bounded264.jar", "\">=26.4 <26.5\"", GONE_CLASS)));
        assertEquals("26.4.0", detect(fabric("wildcard264.jar", "\"26.4.x\"", GONE_CLASS)));
        assertEquals("26.4", detect(fabric("list.jar", "[\"~26.3\", \"~26.4\"]", GONE_CLASS)),
                "the entry that admits 26.4 starts at 26.4");
    }

    @Test
    @DisplayName("ForgeModTransformer translates a 26.3 build inside a range holding 26.4 from 26.3, as the detector does")
    void forgeTransformerSetsTheSameSourceVersion() throws IOException {
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        try {
            // A redirect only for mods known to be built for 26.3 or later shows the source version the transform set.
            transformer.registerClassRedirect(PROBE, PROBE_MOVED);
            transformer.limitClassRedirectToModsFrom(PROBE, "26.3");
            assertTranslatedFrom263("particlerain", "[26.3,26.4]");
            assertTranslatedFrom263("spawnanimations", "[1.20.5,26.4.9]");
        } finally {
            transformer.clearRedirectsForTesting();
        }
    }

    @Test
    @DisplayName("Fabric ~26.3 and 26.3.x do not admit 26.4, so they keep translating from 26.3")
    void fabricPredicatesBelowTheHostAreUnchanged() throws IOException {
        assertEquals("26.3", detect(fabric("tilde.jar", "\"~26.3\"", NEW_CLASS)));
        assertEquals("26.3.0", detect(fabric("wildcard.jar", "\"26.3.x\"", NEW_CLASS)));
        assertEquals("26.3", detect(fabric("open-fabric.jar", "\">=26.3\"", NEW_CLASS)), "open ranges are unchanged");
    }

    private void assertTranslatedFrom263(String name, String range) throws IOException {
        Path jar = ReleaseNameJars.neoForgeMod(tmp.resolve(name + ".jar"), range,
                Map.of("mod/Main", ReleaseNameJars.classUsing("mod/Main", List.of(PROBE), List.of(GONE_METHOD))));
        Path output = new ForgeModTransformer("26.4").translateOrThrow(jar,
                Files.createDirectories(tmp.resolve(name + "-out")), SyntheticLibraries.NONE);
        assertTrue(output.getFileName().toString().endsWith("-retromod.jar"), range + " is translated, not copied");
        assertTrue(castTypes(output, "mod/Main").contains(PROBE_MOVED),
                range + " is translated from 26.3, not from its lower bound");
    }

    private static java.util.Set<String> castTypes(Path jar, String className) throws IOException {
        java.util.Set<String> types = new java.util.HashSet<>();
        try (JarFile file = new JarFile(jar.toFile())) {
            ClassNode node = new ClassNode();
            new ClassReader(file.getInputStream(file.getEntry(className + ".class")).readAllBytes()).accept(node, 0);
            for (MethodNode method : node.methods) {
                for (AbstractInsnNode insn : method.instructions) {
                    if (insn instanceof TypeInsnNode cast) types.add(cast.desc);
                }
            }
        }
        return types;
    }

    private Path neo(String name, String range, String... names) throws IOException {
        return ReleaseNameJars.neoForgeMod(tmp.resolve(name), range,
                ReleaseNameJars.classes(Map.of("mod/Main", names)));
    }

    private Path fabric(String name, String minecraftJson, String... names) throws IOException {
        return ReleaseNameJars.fabricMod(tmp.resolve(name), minecraftJson,
                ReleaseNameJars.classes(Map.of("mod/Main", names)));
    }

    private static String detect(Path jar) throws IOException {
        return new ModVersionDetector().detectVersion(jar).targetMcVersion();
    }
}
