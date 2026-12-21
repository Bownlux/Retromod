/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.common;

import com.mojang.serialization.Codec;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.SavedDataStorage;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/** NeoForge 26.4.0.0's saved data types built from level factories, on later builds whose types hold a plain supplier and codec. */
public final class LegacySavedDataTypes {

    /** NeoForge 26.4.0.0's {@code SavedDataType.Factory}: makes a value for the level whose storage asks. */
    @FunctionalInterface
    public interface Factory<T> {
        T create(ServerLevel level);
    }

    // Each type a mod built from factories, with the factories, so a storage call can make the type for its level.
    private static final Map<SavedDataType<?>, Factories<?>> TEMPLATES = Collections.synchronizedMap(new IdentityHashMap<>());
    // Per storage, the type made for its level. The storage's own cache keeps that type while it holds data under it.
    private static final Map<SavedDataStorage, Map<SavedDataType<?>, WeakReference<SavedDataType<?>>>> PER_STORAGE = new WeakHashMap<>();

    private LegacySavedDataTypes() {}

    /** {@code new SavedDataType(id, factory, codecFactory)}. */
    public static <T extends SavedData> SavedDataType<T> of(Identifier id, Factory<T> factory, Factory<Codec<T>> codec) {
        return of(id, factory, codec, null);
    }

    /** {@code new SavedDataType(id, factory, codecFactory, fixType)}. */
    public static <T extends SavedData> SavedDataType<T> of(Identifier id, Factory<T> factory, Factory<Codec<T>> codec, DataFixTypes fixType) {
        // Read directly, the type hands its factories no level, as 26.4.0.0's constructor() and codec() did.
        SavedDataType<T> template = new SavedDataType<>(id, () -> factory.create(null),
                Codec.lazyInitialized(() -> codec.create(null)), fixType);
        TEMPLATES.put(template, new Factories<>(id, factory, codec, fixType));
        return template;
    }

    /** {@code storage.computeIfAbsent(type)}. */
    public static <T extends SavedData> T computeIfAbsent(SavedDataStorage storage, SavedDataType<T> type) {
        return storage.computeIfAbsent(forStorage(storage, type));
    }

    /** {@code storage.get(type)}. */
    public static <T extends SavedData> T get(SavedDataStorage storage, SavedDataType<T> type) {
        return storage.get(forStorage(storage, type));
    }

    /** {@code storage.set(type, data)}. */
    public static <T extends SavedData> void set(SavedDataStorage storage, SavedDataType<T> type, T data) {
        storage.set(forStorage(storage, type), data);
    }

    /** The type for {@code storage}'s level when {@code type} came from factories, else {@code type} itself. */
    @SuppressWarnings("unchecked")
    static <T extends SavedData> SavedDataType<T> forStorage(SavedDataStorage storage, SavedDataType<T> type) {
        Factories<T> factories = (Factories<T>) TEMPLATES.get(type);
        if (factories == null) return type;
        synchronized (PER_STORAGE) {
            Map<SavedDataType<?>, WeakReference<SavedDataType<?>>> types = PER_STORAGE.computeIfAbsent(storage, key -> new HashMap<>());
            WeakReference<SavedDataType<?>> known = types.get(type);
            SavedDataType<T> made = known == null ? null : (SavedDataType<T>) known.get();
            // The storage caches data by type, so every call for one storage must hand it the same type.
            if (made == null) {
                made = factories.forLevel(levelOf(storage));
                types.put(type, new WeakReference<>(made));
            }
            return made;
        }
    }

    // 26.4.0.0's storage carried its level; a level's storage is the one it hands out, and the server's own storage has none.
    static ServerLevel levelOf(SavedDataStorage storage) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return null;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getDataStorage() == storage) return level;
        }
        return null;
    }

    /** The factories of one old type, which make its type for a level. */
    record Factories<T extends SavedData>(Identifier id, Factory<T> factory, Factory<Codec<T>> codec, DataFixTypes fixType) {
        SavedDataType<T> forLevel(ServerLevel level) {
            return new SavedDataType<>(id, () -> factory.create(level), codec.create(level), fixType);
        }
    }
}
