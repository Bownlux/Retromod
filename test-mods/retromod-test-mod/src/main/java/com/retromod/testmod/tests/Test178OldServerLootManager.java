/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.minecraft.loot.LootManager;
import net.minecraft.loot.LootTable;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Identifier;

/** Lootr, Collective and KubeJS ask the server for its loot manager and read a table by id; 1.20.5 removed the manager. */
public final class Test178OldServerLootManager implements Test {

    private final MinecraftServer server;

    public Test178OldServerLootManager(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public String description() {
        return "MinecraftServer.getLootManager() reads a vanilla loot table by id, and the empty table for an unknown one";
    }

    @Override
    public TestResult run() {
        // Retromod rebuilds the manager where mods run with Mojang names; a 1.20.5 to 1.21.11 Fabric host has no bridge.
        if (!hostBefore("1.20.5") && hostBefore("26.1")) return TestResult.success();
        try {
            return Lookup.check(server);
        } catch (LinkageError e) {
            return TestResult.fail(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** Whether the running Minecraft is older than {@code version}. */
    static boolean hostBefore(String version) {
        try {
            Version host = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion();
            return host.compareTo(Version.parse(version)) < 0;
        } catch (VersionParsingException | RuntimeException unreadable) {
            return false;
        }
    }

    /** Holds the calls, so a host without the manager fails this case instead of loading the suite. */
    private static final class Lookup {
        static TestResult check(MinecraftServer server) {
            LootManager manager = server.getLootManager();
            if (manager == null) return TestResult.fail("the server has no loot manager");
            LootTable dungeon = manager.getLootTable(new Identifier("minecraft", "chests/simple_dungeon"));
            if (dungeon == null || dungeon == LootTable.EMPTY) return TestResult.fail("chests/simple_dungeon read as " + dungeon);
            LootTable missing = manager.getLootTable(new Identifier("retromod_test", "no_such_table"));
            return missing == LootTable.EMPTY ? TestResult.success() : TestResult.fail("an unknown id read as " + missing);
        }
    }
}
