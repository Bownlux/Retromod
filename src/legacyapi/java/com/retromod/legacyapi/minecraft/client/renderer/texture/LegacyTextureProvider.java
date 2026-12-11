/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import com.retromod.shim.common.embedded.LegacyLog;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.texture.TextureProvider;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.nio.file.Path;

/** Hands 26.4's texture manager one old-style texture a mod registered under an id. */
final class LegacyTextureProvider implements TextureProvider<TextureProvider.IntermediaryResources, TextureHandle> {

    // A dynamic texture has nothing to load from resources.
    private static final IntermediaryResources NOTHING = () -> {};

    private final LegacyAbstractTexture texture;

    LegacyTextureProvider(LegacyAbstractTexture texture) {
        this.texture = texture;
    }

    @Override
    public IntermediaryResources prepareState(ResourceManager manager, Identifier id) throws IOException {
        return texture instanceof LegacyReloadableTexture reloadable ? reloadable.loadContents(manager) : NOTHING;
    }

    @Override
    public IntermediaryResources missingState() {
        return texture instanceof LegacyReloadableTexture ? TextureContents.createMissing() : NOTHING;
    }

    @Override
    public TextureHandle createTexture(IntermediaryResources resources, Identifier id) {
        if (texture instanceof LegacyReloadableTexture reloadable && resources instanceof TextureContents contents) {
            reloadable.apply(contents);
        }
        return texture;
    }

    // The texture dump (F3 + S) reaches an old texture that could dump itself, as 26.3's did.
    @Override
    public void dumpContents(Identifier id, Path dir, TextureHandle handle) {
        if (!(texture instanceof LegacyDumpable dumpable)) return;
        try {
            dumpable.dumpContents(id, dir);
        } catch (IOException | RuntimeException failed) {
            LegacyLog.warn("Retromod could not dump the old texture " + id + ": " + failed);
        }
    }

    // A reload asks to release before it creates again; the old texture lives on, as it did on 26.3, until the mod
    // or release(id) closes it. A reloadable texture replaces its GPU objects when the new contents apply.
    @Override
    public void releaseTexture(TextureHandle handle) {}
}
