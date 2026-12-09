/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Keeps the jars translated this launch out of mods/ while Hotwire may add them to the running game. */
final class HotwireHold {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-Hotwire");
    // Hotwire lists any jar in mods/ as already on, so a jar it should add has to wait elsewhere.
    static final String FOLDER = "retromod-input/hotwire";

    private HotwireHold() {}

    /** Moves {@code jars} out of mods/ and returns where they now wait; what is left installs when the game closes. */
    static List<Path> hold(Path gameDir, List<Path> jars) {
        Path folder = gameDir.resolve(FOLDER);
        List<Path> held = new ArrayList<>();
        try {
            Files.createDirectories(folder);
            for (Path jar : jars) {
                Path target = folder.resolve(jar.getFileName().toString());
                Files.move(jar, target, StandardCopyOption.REPLACE_EXISTING);
                held.add(target);
            }
        } catch (IOException e) {
            // Whatever already moved goes back, so the restart loads every jar.
            LOGGER.warn("Retromod could not hold the translated jars for Hotwire: {}", e.getMessage());
            release(gameDir);
            return List.of();
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> release(gameDir), "Retromod held jars"));
        return held;
    }

    /** Puts every jar still waiting into mods/, unless Hotwire already copied it there, and returns the jars installed. */
    static List<Path> release(Path gameDir) {
        Path folder = gameDir.resolve(FOLDER);
        Path mods = gameDir.resolve("mods");
        List<Path> installed = new ArrayList<>();
        if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) return installed;
        try (Stream<Path> jars = Files.list(folder)) {
            for (Path jar : jars.filter(p -> p.getFileName().toString().endsWith(".jar")).toList()) {
                Path target = mods.resolve(jar.getFileName().toString());
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                    Files.delete(jar);
                } else {
                    Files.move(jar, target);
                    installed.add(target);
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Retromod could not move the jars in {} into mods/: {}. Move them by hand.", FOLDER,
                    e.getMessage());
        }
        // The folder exists only while jars wait for Hotwire.
        try {
            Files.deleteIfExists(folder);
        } catch (IOException notEmpty) {
            // A jar that could not move keeps its folder.
        }
        return installed;
    }
}
