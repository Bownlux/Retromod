/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** 26.3's TextureManager.PendingReload: an old reloadable texture and its contents loading in the background. */
public final class LegacyPendingReload {

    private final LegacyReloadableTexture texture;
    private final CompletableFuture<TextureContents> newContents;

    public LegacyPendingReload(LegacyReloadableTexture texture, CompletableFuture<TextureContents> newContents) {
        this.texture = texture;
        this.newContents = newContents;
    }

    /** 26.3's {@code TextureManager.scheduleLoad}: loads the texture's contents on {@code executor}; 26.4 loads only its providers. */
    public static LegacyPendingReload scheduleLoad(ResourceManager manager, LegacyReloadableTexture texture, Executor executor) {
        return new LegacyPendingReload(texture, CompletableFuture.supplyAsync(() -> load(manager, texture), executor));
    }

    /** 26.1's {@code TextureManager.scheduleLoad}: the same load, without the missing-file warning its id was for. */
    public static LegacyPendingReload scheduleLoad(ResourceManager manager, Identifier id, LegacyReloadableTexture texture, Executor executor) {
        return scheduleLoad(manager, texture, executor);
    }

    public LegacyReloadableTexture texture() {
        return texture;
    }

    public CompletableFuture<TextureContents> newContents() {
        return newContents;
    }

    private static TextureContents load(ResourceManager manager, LegacyReloadableTexture texture) {
        try {
            return texture.loadContents(manager);
        } catch (FileNotFoundException missing) {
            // A texture file no pack has shows the missing texture, as 26.3's reload did; other read errors fail the load.
            return TextureContents.createMissing();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
