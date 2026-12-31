/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Which archive entries a disk that ignores letter case would merge, and how the merged ones are kept. */
class CaseSafeExtractionTest {

    @Test
    @DisplayName("a file that differs only in case from an earlier one stays off the disk")
    void fileCaseCollision() {
        CaseSafeExtraction names = new CaseSafeExtraction("mod.jar");

        assertTrue(names.claim("org/embedded/a/M.class"));
        assertFalse(names.claim("org/embedded/a/m.class"), "m.class lands on M.class on macOS and Windows");
        assertTrue(names.claim("org/embedded/a/N.class"), "an unrelated name in the same folder still goes to disk");
    }

    @Test
    @DisplayName("a file under a folder that differs only in case from an earlier folder stays off the disk")
    void folderCaseCollision() {
        CaseSafeExtraction names = new CaseSafeExtraction("mod.jar");

        assertTrue(names.claim("a/B/x.class"));
        assertFalse(names.claim("a/b/y.class"), "a/b/y.class would land in a/B/ on a disk that ignores case");
        assertFalse(names.claim("a/b"), "the folder entry itself merges with a/B too");
        assertTrue(names.claim("a/B/z.class"), "the first spelling keeps its folder");
        assertTrue(names.claim("a/B"), "repeating the first spelling is no collision");
    }

    @Test
    @DisplayName("a file whose name folds onto an earlier folder stays off the disk")
    void fileFoldsOntoFolder() {
        CaseSafeExtraction names = new CaseSafeExtraction("mod.jar");

        assertTrue(names.claim("a/Data/x.json"));
        assertFalse(names.claim("a/data"), "a file a/data cannot sit beside the folder a/Data on such a disk");
    }

    @Test
    @DisplayName("names are compared composed, as macOS compares them")
    void composedAndDecomposedNamesCollide() {
        CaseSafeExtraction names = new CaseSafeExtraction("mod.jar");

        assertTrue(names.claim("lang/caf\u00e9.json"));
        assertFalse(names.claim("lang/cafe\u0301.json"), "the decomposed spelling is the same file on APFS");
        assertFalse(names.claim("lang/CAF\u00c9.json"));
    }

    @Test
    @DisplayName("held entries keep their bytes in archive order under their exact names")
    void heldEntriesKeepTheirBytes() throws IOException {
        CaseSafeExtraction names = new CaseSafeExtraction("mod.jar");

        assertEquals(3, names.hold("a/m.class", stream("one"), 100));
        assertEquals(3, names.hold("a/b/y.class", stream("two"), 100));

        assertEquals(List.of("a/m.class", "a/b/y.class"), List.copyOf(names.held().keySet()));
        assertArrayEquals("one".getBytes(StandardCharsets.UTF_8), names.held().get("a/m.class"));
    }

    @Test
    @DisplayName("a held entry keeps the limit its file would have, and all held entries share one limit")
    void heldEntriesAreBounded() throws IOException {
        CaseSafeExtraction names = new CaseSafeExtraction("mod.jar", 10);

        assertThrows(IOException.class, () -> names.hold("a/big.class", stream("0123456789"), 5),
                "the per-entry limit still applies in memory");
        names.hold("a/m.class", stream("012345"), 100);
        IOException full = assertThrows(IOException.class, () -> names.hold("a/n.class", stream("012345"), 100));
        assertTrue(full.getMessage().contains("mod.jar") && full.getMessage().contains("letter case"),
                full.getMessage());
    }

    @Test
    @DisplayName("only classes outside META-INF go through the class pass")
    void classNames() {
        assertEquals("a/m", CaseSafeExtraction.className("a/m.class"));
        assertNull(CaseSafeExtraction.className("META-INF/versions/17/a/m.class"));
        assertNull(CaseSafeExtraction.className("assets/a/m.png"));
    }

    private static ByteArrayInputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
