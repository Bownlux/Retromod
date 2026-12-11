/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.client.model;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;

/** Fabric API's 1.20.3 to 1.21.1 preparable model loading plugin shapes, served by 26.x's plugin API. */
public final class LegacyPreparablePlugins {

    private LegacyPreparablePlugins() {}

    /** An old data loader, which read a resource manager where 26.x hands over the reload's shared state. */
    @FunctionalInterface
    public interface DataLoader<T> extends PreparableModelLoadingPlugin.DataLoader<T> {

        CompletableFuture<T> load(ResourceManager manager, Executor executor);

        @Override
        default CompletableFuture<T> load(PreparableReloadListener.SharedState state, Executor executor) {
            return load(state.resourceManager(), executor);
        }
    }

    /** An old plugin, whose {@code onInitializeModelLoader} 26.x renamed to {@code initialize}. */
    @FunctionalInterface
    public interface Plugin<T> extends PreparableModelLoadingPlugin<T> {

        void onInitializeModelLoader(T data, ModelLoadingPlugin.Context pluginContext);

        @Override
        default void initialize(T data, ModelLoadingPlugin.Context pluginContext) {
            onInitializeModelLoader(data, pluginContext);
        }
    }

    /** An old data loader lambda, typed as the host loader the mod's code names. */
    public static PreparableModelLoadingPlugin.DataLoader<?> wrap(DataLoader<?> loader) {
        return loader;
    }

    /** {@code loader.load(manager, executor)}: an old loader's own method; a 26.x loader needs a reload's shared state. */
    public static CompletableFuture<?> load(PreparableModelLoadingPlugin.DataLoader<?> loader, ResourceManager manager,
            Executor executor) {
        if (loader instanceof DataLoader<?> old) return old.load(manager, executor);
        throw new UnsupportedOperationException("A data loader built for Minecraft 26.x reads a reload's shared state, which an old"
                + " caller of load(ResourceManager, Executor) does not have: " + loader);
    }
}
