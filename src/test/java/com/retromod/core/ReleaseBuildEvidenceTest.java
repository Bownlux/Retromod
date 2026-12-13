/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.retromod.core.ReleaseNameJars.GONE_CLASS;
import static com.retromod.core.ReleaseNameJars.GONE_METHOD;
import static com.retromod.core.ReleaseNameJars.NEW_CLASS;
import static com.retromod.core.ReleaseNameJars.SHARED_CLASS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** A jar's classes tell a build for the release before the host from one that knows the host. */
class ReleaseBuildEvidenceTest {

    @TempDir
    Path tmp;

    @Test
    @DisplayName("26.4 hosts compare against 26.3; hosts without a table have no previous release")
    void previousReleaseComesFromTheTable() {
        assertEquals("26.3", ReleaseBuildEvidence.previousRelease("26.4"));
        assertEquals("26.3", ReleaseBuildEvidence.previousRelease("26.4.1"));
        assertNull(ReleaseBuildEvidence.previousRelease("26.3"), "26.3 hosts keep their behavior");
        assertNull(ReleaseBuildEvidence.previousRelease("1.21.11"));
        assertNull(ReleaseBuildEvidence.previousRelease(null));
    }

    @Test
    @DisplayName("a class 26.4 removed marks a 26.3 build")
    void goneClassIsPrevious() throws IOException {
        Path jar = mod("gone-class.jar", Map.of("mod/Renderer", new String[] {GONE_CLASS, SHARED_CLASS}));
        assertEquals(ReleaseBuildEvidence.Verdict.PREVIOUS, ReleaseBuildEvidence.judge(jar, "26.4"));
    }

    @Test
    @DisplayName("a method 26.4 removed from a class it kept marks a 26.3 build (Spawn Animations' Commands.getDispatcher)")
    void goneMethodIsPrevious() throws IOException {
        Path jar = mod("gone-method.jar", Map.of("mod/neoforge/sendConfig", new String[] {GONE_METHOD}));
        assertEquals(ReleaseBuildEvidence.Verdict.PREVIOUS, ReleaseBuildEvidence.judge(jar, "26.4"));
    }

    @Test
    @DisplayName("a removed class named only in a field's descriptor still counts")
    void goneClassInDescriptorIsPrevious() throws IOException {
        Path jar = ReleaseNameJars.neoForgeMod(tmp.resolve("descriptor.jar"), "[26.3,26.4]",
                Map.of("mod/Holder", ReleaseNameJars.classWithFieldOf("mod/Holder",
                        "com/mojang/renderpearl/api/pipeline/RenderPipeline")));
        assertEquals(ReleaseBuildEvidence.Verdict.PREVIOUS, ReleaseBuildEvidence.judge(jar, "26.4"));
    }

    @Test
    @DisplayName("a jar that also names 26.4's own classes knows 26.4, like emotecraft's v26_4 package beside pre264")
    void newNamesWinOverOldOnes() throws IOException {
        Map<String, String[]> classes = new LinkedHashMap<>();
        classes.put("mod/pre264/Compat", new String[] {GONE_CLASS, GONE_METHOD});
        classes.put("mod/v26_4/Compat", new String[] {NEW_CLASS});
        Path jar = mod("multi-version.jar", classes);
        assertEquals(ReleaseBuildEvidence.Verdict.HOST, ReleaseBuildEvidence.judge(jar, "26.4"));
    }

    @Test
    @DisplayName("names both releases have say nothing")
    void sharedNamesAreNone() throws IOException {
        Path jar = mod("shared.jar", Map.of("mod/Main", new String[] {SHARED_CLASS}));
        assertEquals(ReleaseBuildEvidence.Verdict.NONE, ReleaseBuildEvidence.judge(jar, "26.4"));
    }

    @Test
    @DisplayName("a host with no table judges nothing")
    void hostWithoutTableIsNone() throws IOException {
        Path jar = mod("on-263.jar", Map.of("mod/Renderer", new String[] {GONE_CLASS}));
        assertEquals(ReleaseBuildEvidence.Verdict.NONE, ReleaseBuildEvidence.judge(jar, "26.3"));
    }

    private Path mod(String name, Map<String, String[]> classes) throws IOException {
        return ReleaseNameJars.neoForgeMod(tmp.resolve(name), "[26.3,26.4]", ReleaseNameJars.classes(classes));
    }
}
