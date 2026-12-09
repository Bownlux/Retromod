/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HotwireHoldTest {

    @Test
    void heldJarsLeaveModsAndComeBackOnRelease(@TempDir Path game) throws Exception {
        Path jar = Files.writeString(Files.createDirectories(game.resolve("mods")).resolve("old-retromod.jar"), "jar");

        List<Path> held = HotwireHold.hold(game, List.of(jar));

        assertEquals(List.of(game.resolve(HotwireHold.FOLDER).resolve("old-retromod.jar")), held);
        assertFalse(Files.exists(jar), "Hotwire sees any jar in mods/ as already on, so the jar waits elsewhere");
        assertEquals(List.of(jar), HotwireHold.release(game), "what Hotwire did not add goes back for the restart");
        assertTrue(Files.exists(jar));
        assertFalse(Files.exists(game.resolve(HotwireHold.FOLDER)), "the folder is gone once nothing waits in it");
    }

    @Test
    void aJarHotwireAlreadyCopiedIsNotInstalledTwice(@TempDir Path game) throws Exception {
        Path mods = Files.createDirectories(game.resolve("mods"));
        HotwireHold.hold(game, List.of(Files.writeString(mods.resolve("old-retromod.jar"), "jar")));
        // Hotwire added the held jar and copied it into mods/ under the same name.
        Files.writeString(mods.resolve("old-retromod.jar"), "hotwire's copy");

        assertEquals(List.of(), HotwireHold.release(game));
        assertEquals("hotwire's copy", Files.readString(mods.resolve("old-retromod.jar")));
        assertFalse(Files.exists(game.resolve(HotwireHold.FOLDER)));
    }
}
