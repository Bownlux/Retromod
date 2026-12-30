/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.oldshape.v26_1;

import com.google.common.collect.ImmutableList;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.retromod.shim.common.embedded.LegacyLog;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistrySetBuilder;
import net.minecraft.data.registries.RegistryPatchGenerator;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.VanillaPackResources;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.StrictJsonParser;

/** 26.1 data, resource and network calls on 26.4. */
public final class DataCalls {

    private DataCalls() {}

    /** {@code VanillaRegistries.createLookup()}, renamed. */
    public static HolderLookup.Provider createLookup() {
        return VanillaRegistries.createWorldLookup();
    }

    /** {@code RegistryPatchGenerator.createLookup(CompletableFuture, RegistrySetBuilder)}, renamed. */
    public static CompletableFuture<RegistrySetBuilder.PatchedRegistries> createLookup(
            CompletableFuture<HolderLookup.Provider> registries, RegistrySetBuilder builder) {
        return RegistryPatchGenerator.createWorldLookup(registries, builder);
    }

    /** {@code VanillaPackResources.getResource(PackType, Identifier)}: vanilla resources moved behind a full pack view. */
    public static IoSupplier<InputStream> getResource(VanillaPackResources resources, PackType type, Identifier id) {
        return resources.fullResources().getResource(type, id);
    }

    /** {@code VanillaPackResources.getRootResource(String...)}. */
    public static IoSupplier<InputStream> getRootResource(VanillaPackResources resources, String[] path) {
        return resources.fullResources().getRootResource(path);
    }

    /** {@code NbtUtils.prettyPrint(Tag, boolean)}: 26.4 prints only as a component, with the same text in another layout. */
    public static String prettyPrint(Tag tag, boolean withBinaryBlobs) {
        return NbtUtils.toPrettyComponent(tag).getString();
    }

    /** {@code NbtUtils.prettyPrint(StringBuilder, Tag, int, boolean)}, in the same layout as {@link #prettyPrint(Tag, boolean)}. */
    public static StringBuilder prettyPrint(StringBuilder out, Tag tag, int indent, boolean withBinaryBlobs) {
        return out.append(NbtUtils.toPrettyComponent(tag).getString());
    }

    private static ImmutableList<Holder.Reference<SoundEvent>> goatHorns;

    /** {@code SoundEvents.GOAT_HORN_SOUND_VARIANTS}: 26.4 keeps a plain list of holders, copied once into the old list type. */
    @SuppressWarnings("unchecked")
    public static ImmutableList<Holder.Reference<SoundEvent>> goatHornSoundVariants() {
        ImmutableList<Holder.Reference<SoundEvent>> list = goatHorns;
        if (list == null) {
            ImmutableList.Builder<Holder.Reference<SoundEvent>> copy = ImmutableList.builder();
            for (Holder<SoundEvent> sound : SoundEvents.GOAT_HORN_SOUND_VARIANTS) copy.add((Holder.Reference<SoundEvent>) sound);
            goatHorns = list = copy.build();
        }
        return list;
    }

    /** {@code TextureManager.INTENTIONAL_MISSING_TEXTURE}: the same id; 26.4 no longer treats it as an intended blank. */
    public static Identifier intentionalMissingTexture() {
        return Identifier.withDefaultNamespace("");
    }

    /** {@code SimpleJsonResourceReloadListener.scanDirectory(...)}, which 26.4 removed: strict JSON, decoded by {@code codec}. */
    public static <T> void scanDirectory(ResourceManager manager, FileToIdConverter lister, DynamicOps<JsonElement> ops,
            Codec<T> codec, Map<Identifier, T> out) {
        // A file that fails is logged and left out, and a second file for one id is an error, as in 26.1.
        for (Map.Entry<Identifier, Resource> file : lister.listMatchingResources(manager).entrySet()) {
            Identifier id = lister.fileToId(file.getKey());
            T value = decode(file.getValue(), file.getKey(), ops, codec);
            if (value != null && out.putIfAbsent(id, value) != null) {
                throw new IllegalStateException("Two data files define " + id + "; the second one is " + file.getKey());
            }
        }
    }

    private static <T> T decode(Resource file, Identifier path, DynamicOps<JsonElement> ops, Codec<T> codec) {
        try (Reader reader = file.openAsReader()) {
            DataResult<T> decoded = codec.parse(ops, StrictJsonParser.parse(reader));
            Optional<DataResult.Error<T>> error = decoded.error();
            if (error.isEmpty()) return decoded.getOrThrow();
            LegacyLog.warn("Skipped the data file " + path + ": " + error.get().message());
        } catch (IOException | IllegalArgumentException | JsonParseException unreadable) {
            LegacyLog.warn("Skipped the data file " + path + ": " + unreadable);
        }
        return null;
    }

    private static volatile Field channel;

    /** {@code Connection.isEncrypted()}: whether the private channel has a decrypt handler, or false when it cannot be read. */
    public static boolean isEncrypted(Connection connection) {
        try {
            // 26.1 kept a flag beside the handler; 26.4 keeps only the handler, on a private channel.
            Field field = channel;
            if (field == null) {
                field = Connection.class.getDeclaredField("channel");
                field.setAccessible(true);
                channel = field;
            }
            Object open = field.get(connection);
            return open instanceof io.netty.channel.Channel netty && netty.pipeline().get("decrypt") != null;
        } catch (ReflectiveOperationException | RuntimeException unreadable) {
            return false;
        }
    }
}
