/*
 * Retromod: Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux
 */
package com.retromod.shim.forge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.VersionShim;
import com.retromod.util.McReflect;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Forge 1.16.5 to 1.17: Mojang's class names replaced MCP's, getAllTags() went, and RegistryObject moved. */
public class Forge_1_16_5_to_1_17 implements VersionShim {

    @Override public String getShimName() { return "Forge 1.16.5 to 1.17"; }
    @Override public String getSourceVersion() { return "1.16.5"; }
    @Override public String getTargetVersion() { return "1.17"; }
    @Override public String getModLoaderType() { return "forge"; }

    @Override
    public void registerRedirects(RetromodTransformer transformer) {
        // 1.16.5 still uses the legacy Forge/MCP class namespace. Reuse the host-validated
        // direct move table so the entire package migration runs, not only member shims.
        new Forge_1_12_2_to_1_13_2().loadDirectClassMoves(transformer);
        loadMcpClassNames(transformer);
        registerConfigMoves(transformer);
        // 1.17 moved RegistryObject from fml to registries with the same members; NeoForge's chain takes it on to DeferredHolder.
        transformer.registerClassRedirect("net/minecraftforge/fml/RegistryObject", "net/minecraftforge/registries/RegistryObject");
        transformer.registerClassRedirect(
            "net/minecraft/block/FlowingFluidBlock",
            "net/minecraft/world/level/block/LiquidBlock"
        );
        String properties = "net/minecraft/world/level/block/state/BlockBehaviour$Properties";
        String result = "L" + properties + ";";
        transformer.registerArgDropMethodRedirect(
            properties, "of",
            "(Lnet/minecraft/block/material/Material;)" + result,
            properties, "of", "()" + result
        );
        transformer.registerArgDropMethodRedirect(
            properties, "of",
            "(Lnet/minecraft/block/material/Material;"
                    + "Lnet/minecraft/world/level/material/MapColor;)" + result,
            properties, "of", "()" + result
        );
    }

    private static final String MCP_CLASS_NAMES = "/retromod/forge-mcp-class-names.tsv";
    private static final String MCP_CLASS_NAMES_HOSTS = "/retromod/forge-mcp-class-names-hosts.tsv";
    /**
     * The first version whose Forge mods take the table, and the first that uses Mojang's names. MCPConfig named
     * classes from 1.13, but the table is built from 1.14.4 on, and 1.13.2 used some names for other classes.
     */
    static final String FIRST_MCP_NAMED = "1.14";
    static final String FIRST_MOJANG_NAMED = "1.17";

    // A test switches both tables off to see which names the rest of the game maps on its own.
    static boolean mcpClassNamesOffForTesting;

    /** One row of the MCP class name table: the class it names, and the first 26.x host it no longer applies to. */
    record McpClassName(String mcpName, String target, boolean live, String untilHost) {}

    /** Moves the MCP class names of Forge mods for 1.14 to 1.16.5 onto the host's classes; returns how many. */
    static int loadMcpClassNames(RetromodTransformer transformer) {
        if (mcpClassNamesOffForTesting) return 0;
        String host = RetromodVersion.TARGET_MC_VERSION;
        // The 26.x targets were checked on 26.x hosts. An older host takes the name each class has on that host.
        boolean newHost = RetromodVersion.isUnobfuscatedTarget(host);
        if (!newHost && RetromodVersion.compareMcVersions(host, FIRST_MOJANG_NAMED) < 0) return 0;
        Map<String, String> existing = transformer.getClassRedirects();
        int registered = 0;
        for (McpClassName row : mcpClassNames()) {
            // Past its last 26.x host the chain no longer ends on a host class, so the name stays unresolved.
            boolean pastLastHost = !row.untilHost().equals("*")
                    && !RetromodVersion.mcVersionExceeds(row.untilHost(), host);
            if (newHost && pastLastHost) continue;
            // A name another shim already takes keeps that redirect, and the limits below would bind it too.
            if (existing.containsKey(row.mcpName())) continue;
            // A name with no class on an older host stays as it is.
            String target = newHost ? row.target() : olderHostTarget(row.mcpName(), host);
            if (target == null) continue;
            registerRow(transformer, row.mcpName(), target, row.live());
            registered++;
        }
        if (newHost) return registered;
        // The names the 26.x table leaves out: those MCP kept from 1.12.2, such as Block, which the 1.12.2 table maps on
        // hosts up to 1.21.1, names 26.x gives the class itself, such as Util, and classes 26.x removed or rebuilt.
        for (HostRow row : HostTargets.OUTSIDE_26X_TABLE) {
            if (existing.containsKey(row.mcpName())) continue;
            String target = row.target(host, loader());
            if (target == null) continue;
            registerRow(transformer, row.mcpName(), target, row.live());
            registered++;
        }
        return registered;
    }

    private static void registerRow(RetromodTransformer transformer, String mcpName, String target, boolean live) {
        transformer.registerClassRedirect(mcpName, target);
        // 1.12.2 and 1.13.2 used some of these names for other classes.
        transformer.limitClassRedirectToModsFrom(mcpName, FIRST_MCP_NAMED);
        // A host or a Mojang-named version also has a class under this name, so only a mod known to be older
        // takes it. Any other MCP name comes from MCP-era code, even in a jar whose pack format says 1.18.
        if (live) transformer.limitClassRedirectToKnownModsBefore(mcpName, FIRST_MOJANG_NAMED);
    }

    /** The loader the host table's per-loader entries name. */
    private static String loader() {
        return McReflect.isNeoForge() ? "neoforge" : "forge";
    }

    /** The bundled MCP class name table, read once. */
    static List<McpClassName> mcpClassNames() {
        return McpClassNames.ROWS;
    }

    /** Every row of the host table, for checks against the game's registrations. */
    static List<HostRow> hostRows() {
        return List.copyOf(HostTargets.ROWS.values());
    }

    /** The host table's rows for the names the 26.x table leaves out. */
    static List<HostRow> rowsOutside26xTable() {
        return HostTargets.OUTSIDE_26X_TABLE;
    }

    /** The class an MCP name moves to on a host from 1.17 to 1.21.11 for this loader, or null when it stays as it is there. */
    static String olderHostTarget(String mcpName, String host) {
        HostRow row = HostTargets.ROWS.get(mcpName);
        return row == null ? null : row.target(host, loader());
    }

    /** One version's target in the host table, for every loader or for one. */
    record HostEntry(String version, String loader, String target) {}

    /** A row of the host table: the MCP name, whether a newer version uses the name too, and its entries in version order. */
    record HostRow(String mcpName, boolean live, List<HostEntry> entries) {
        /** The last entry at or before {@code host} for {@code loader}, or null when the name stays as it is. */
        String target(String host, String loader) {
            String target = null;
            for (HostEntry entry : entries) {
                if (RetromodVersion.mcVersionExceeds(entry.version(), host)) break;
                if (entry.loader() == null || entry.loader().equals(loader)) target = entry.target();
            }
            return "-".equals(target) ? null : target;
        }
    }

    // Only hosts before 26.1 read the host table, so it has its own holder.
    private static final class HostTargets {
        static final Map<String, HostRow> ROWS = read();
        static final List<HostRow> OUTSIDE_26X_TABLE = outside26xTable();

        /** The rows whose names the 26.x table leaves out. */
        private static List<HostRow> outside26xTable() {
            Set<String> inTable = new HashSet<>();
            for (McpClassName row : mcpClassNames()) inTable.add(row.mcpName());
            return ROWS.values().stream().filter(row -> !inTable.contains(row.mcpName()))
                    .sorted(Comparator.comparing(HostRow::mcpName)).toList();
        }

        private static Map<String, HostRow> read() {
            Map<String, HostRow> rows = new HashMap<>();
            try (InputStream in = Forge_1_16_5_to_1_17.class.getResourceAsStream(MCP_CLASS_NAMES_HOSTS)) {
                if (in == null) return Map.of();
                BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                for (String line; (line = reader.readLine()) != null; ) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    String[] columns = line.split("\t", -1);
                    List<HostEntry> entries = new ArrayList<>();
                    for (int i = 2; i < columns.length; i++) entries.add(entry(columns[i]));
                    rows.put(columns[0], new HostRow(columns[0], columns[1].equals("host"), List.copyOf(entries)));
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Retromod could not read its bundled " + MCP_CLASS_NAMES_HOSTS, e);
            }
            return Map.copyOf(rows);
        }

        /** {@code VERSION=TARGET} or {@code VERSION@LOADER=TARGET}. */
        private static HostEntry entry(String text) {
            String[] parts = text.split("=", 2);
            int at = parts[0].indexOf('@');
            return at < 0 ? new HostEntry(parts[0], null, parts[1])
                    : new HostEntry(parts[0].substring(0, at), parts[0].substring(at + 1), parts[1]);
        }
    }

    private static final class McpClassNames {
        static final List<McpClassName> ROWS = read();

        private static List<McpClassName> read() {
            List<McpClassName> rows = new ArrayList<>();
            try (InputStream in = Forge_1_16_5_to_1_17.class.getResourceAsStream(MCP_CLASS_NAMES)) {
                if (in == null) return List.of();
                BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                for (String line; (line = reader.readLine()) != null; ) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    String[] columns = line.split("\t", -1);
                    if (columns.length < 5) continue;
                    rows.add(new McpClassName(columns[0], columns[1], columns[2].equals("host"), columns[4]));
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Retromod could not read its bundled " + MCP_CLASS_NAMES, e);
            }
            return List.copyOf(rows);
        }
    }

    /**
     * 1.17 moved the config events out of {@code ModConfig} and typed {@code registerConfig}'s spec
     * as {@code IConfigSpec}, so a 1.16 mod's config registration failed with
     * {@code NoSuchMethodError}. On NeoForge the later config bridge takes the call from here.
     */
    private static void registerConfigMoves(RetromodTransformer transformer) {
        String oldEvent = "net/minecraftforge/fml/config/ModConfig$";
        String newEvent = "net/minecraftforge/fml/event/config/ModConfigEvent";
        transformer.registerClassRedirect(oldEvent + "ModConfigEvent", newEvent);
        transformer.registerClassRedirect(oldEvent + "Loading", newEvent + "$Loading");
        transformer.registerClassRedirect(oldEvent + "Reloading", newEvent + "$Reloading");

        String context = "net/minecraftforge/fml/ModLoadingContext";
        String type = "Lnet/minecraftforge/fml/config/ModConfig$Type;";
        String oldSpec = "Lnet/minecraftforge/common/ForgeConfigSpec;";
        String spec = "Lnet/minecraftforge/fml/config/IConfigSpec;";
        for (String fileName : new String[] {"", "Ljava/lang/String;"}) {
            transformer.registerMethodRedirect(context, "registerConfig", "(" + type + oldSpec + fileName + ")V",
                    context, "registerConfig", "(" + type + spec + fileName + ")V");
        }
    }

    @Override
    public String[] getShimClasses() {
        return new String[0];
    }
}
