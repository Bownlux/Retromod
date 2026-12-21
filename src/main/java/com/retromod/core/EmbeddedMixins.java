/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.core;

import com.retromod.shim.neoforge.CommandSourceMixin264;
import com.retromod.shim.neoforge.LegacyNeoForge264Bridge;
import com.retromod.util.RetromodLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.regex.Pattern;

/** Adds a mixin of Retromod's to a mod whose embedded rebuilt class needs a value only the game's own code holds. */
public final class EmbeddedMixins {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod");

    /** A mixin one rebuilt class needs: its simple name, and its bytes given its full name and the rebuilt class's name in the mod. */
    record Companion(String simpleName, BiFunction<String, String, byte[]> generator) {}

    // NeoForge 26.4 posts its command event without the command's source, so the old event view learns it from a hook at the
    // head of Commands.performCommand. The view is registered only by the NeoForge 26.3 to 26.4 step, so only that host gets it.
    private static final Map<String, Companion> COMPANIONS = Map.of(LegacyNeoForge264Bridge.COMMAND_RESULTS,
            new Companion(CommandSourceMixin264.SIMPLE_NAME, CommandSourceMixin264::generate));

    // FML reads [[mixins]] from the toml it loads; a Forge mod's mods.toml becomes neoforge.mods.toml after the embed.
    static final List<String> TOMLS = List.of("META-INF/neoforge.mods.toml", "META-INF/mods.toml");
    // A static mixins = [...] array cannot take [[mixins]] tables.
    private static final Pattern MIXINS_KEY = Pattern.compile("(?m)^\\s*mixins\\s*=");
    // The mixins' own package inside the mod's embedded root; relocated classes keep their full names there, so none is in it.
    private static final String PACKAGE = "mixins/";

    private EmbeddedMixins() {}

    /** Whether a mod that embeds {@code local} gets a mixin of Retromod's. */
    static boolean needed(Set<String> local) {
        return COMPANIONS.keySet().stream().anyMatch(local::contains);
    }

    /** Whether the embed needs this entry's bytes: a toml the added mixin config is listed in. */
    static boolean isToml(String entryName) {
        return TOMLS.contains(entryName);
    }

    /** The entries to add for the rebuilt classes a mod embeds under base: their mixins, a config, and the tomls listing it. */
    static Map<String, byte[]> entries(String base, Set<String> local, Map<String, String> rename, Map<String, byte[]> tomls,
            String label) {
        // local holds the rebuilt classes the mod embeds itself, by their names before embedding; rename gives their new names.
        Map<String, byte[]> mixins = new TreeMap<>();
        for (Map.Entry<String, Companion> companion : COMPANIONS.entrySet()) {
            if (!local.contains(companion.getKey())) continue;
            String name = base + PACKAGE + companion.getValue().simpleName();
            mixins.put(name, companion.getValue().generator().apply(name, rename.get(companion.getKey())));
        }
        if (mixins.isEmpty()) return Map.of();
        // Without a toml that can list the config, nothing is added, and the rebuilt class works without its hook as before.
        if (tomls.isEmpty() || tomls.values().stream().anyMatch(toml -> MIXINS_KEY.matcher(text(toml)).find())) {
            LOGGER.warn("Retromod could not list its mixin for {} in a mods.toml, so old code in it that needs a value only "
                    + "the game holds, such as a command's source, runs without it. Report this with the mod.", label);
            return Map.of();
        }
        Map<String, byte[]> entries = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> mixin : mixins.entrySet()) entries.put(mixin.getKey() + ".class", mixin.getValue());
        String config = configName(base);
        entries.put(config, config(base, mixins.keySet()).getBytes(StandardCharsets.UTF_8));
        for (Map.Entry<String, byte[]> toml : tomls.entrySet()) {
            entries.put(toml.getKey(), listed(text(toml.getValue()), config).getBytes(StandardCharsets.UTF_8));
        }
        LOGGER.debug(RetromodLog.DETAIL, "Added Retromod's mixins {} to {}", mixins.keySet(), label);
        return entries;
    }

    /** Puts {@link #entries} into a jar's entries: a toml replaces the mod's, any other entry must be new. */
    static void addTo(Map<String, byte[]> out, Map<String, byte[]> entries) throws IOException {
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            if (!isToml(entry.getKey()) && out.containsKey(entry.getKey())) {
                throw new IOException("Retromod's mixin collides with an existing jar entry: " + entry.getKey());
            }
            out.put(entry.getKey(), entry.getValue());
        }
    }

    /** The config's resource name: at the jar root as FML looks it up, unique to the mod as FML requires. */
    static String configName(String base) {
        String root = base.substring(SyntheticEmbedder.PREFIX.length(), base.length() - 1);
        return "retromod_" + root + ".mixins.json";
    }

    // Not required, and every injector optional, as Retromod makes every mod's own config.
    private static String config(String base, Set<String> mixins) {
        StringBuilder names = new StringBuilder();
        for (String mixin : mixins) {
            if (names.length() > 0) names.append(", ");
            names.append('"').append(mixin.substring(base.length() + PACKAGE.length())).append('"');
        }
        String pkg = (base + PACKAGE).replace('/', '.');
        return "{\n  \"required\": false,\n  \"minVersion\": \"0.8\",\n  \"package\": \"" + pkg.substring(0, pkg.length() - 1)
                + "\",\n  \"compatibilityLevel\": \"JAVA_17\",\n  \"mixins\": [" + names + "],\n"
                + "  \"injectors\": {\n    \"defaultRequire\": 0\n  }\n}\n";
    }

    // One [[mixins]] table at the end, so no other table's keys move.
    private static String listed(String toml, String config) {
        if (toml.contains("\"" + config + "\"")) return toml;
        String separator = toml.isEmpty() || toml.endsWith("\n") ? "" : "\n";
        return toml + separator + "\n[[mixins]]\n# Retromod's hooks for the compatibility classes it added to this mod.\n"
                + "config = \"" + config + "\"\n";
    }

    private static String text(byte[] toml) {
        return new String(toml, StandardCharsets.UTF_8);
    }
}
