/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.server.packs.resources;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.retromod.shim.common.embedded.LegacyLog;
import net.minecraft.core.Registry;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.StrictJsonParser;

import java.io.IOException;
import java.io.Reader;
import java.util.Map;
import java.util.Optional;

/** {@code SimpleJsonResourceReloadListener.scanDirectory} from before 26.3, which decoded every JSON file of a folder. */
public final class LegacyJsonDirectories {

    private LegacyJsonDirectories() {}

    /** {@code scanDirectory(manager, registry, ops, codec, output)}: the files in the registry's own folder. */
    public static <T> void scanDirectory(ResourceManager manager, ResourceKey<? extends Registry<T>> registry,
            DynamicOps<JsonElement> ops, Codec<T> codec, Map<Identifier, T> output) {
        scanDirectory(manager, FileToIdConverter.registry(registry), ops, codec, output);
    }

    /** {@code scanDirectory(manager, lister, ops, codec, output)}: each listed file, parsed as strict JSON, decoded under its id. */
    public static <T> void scanDirectory(ResourceManager manager, FileToIdConverter lister, DynamicOps<JsonElement> ops,
            Codec<T> codec, Map<Identifier, T> output) {
        for (Map.Entry<Identifier, Resource> entry : lister.listMatchingResources(manager).entrySet()) {
            Identifier file = entry.getKey();
            Identifier id = lister.fileToId(file);
            try (Reader reader = entry.getValue().openAsReader()) {
                DataResult<T> decoded = codec.parse(ops, StrictJsonParser.parse(reader));
                Optional<T> value = decoded.result();
                // A file that decodes joins the output once; a second file with its id is an error, as it was.
                if (value.isPresent()) {
                    if (output.putIfAbsent(id, value.get()) != null) {
                        throw new IllegalStateException("Two data files have the id " + id + "; " + file + " was not read");
                    }
                } else {
                    decoded.error().ifPresent(error -> warn(id, file, error.message()));
                }
            } catch (IllegalArgumentException | IOException | JsonParseException e) {
                warn(id, file, e.toString());
            }
        }
    }

    private static void warn(Identifier id, Identifier file, String reason) {
        LegacyLog.warn("Could not read data file " + file + " as " + id + ": " + reason);
    }
}
