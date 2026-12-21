/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer.texture;

import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;

import java.util.AbstractMap;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 26.3's {@code TextureManager.byPath} on 26.4, whose map holds texture entries: each id reads as the old texture. */
final class LegacyTexturePaths extends AbstractMap<Identifier, LegacyAbstractTexture> {

    private final TextureManager manager;
    private final Map<Identifier, ?> entries;

    LegacyTexturePaths(TextureManager manager, Map<Identifier, ?> entries) {
        this.manager = manager;
        this.entries = entries;
    }

    @Override
    public boolean containsKey(Object id) {
        return entries.containsKey(id);
    }

    @Override
    public int size() {
        return entries.size();
    }

    // The texture an old mod registered, else the host's texture seen through the old getters.
    @Override
    public LegacyAbstractTexture get(Object id) {
        if (!(id instanceof Identifier key) || !entries.containsKey(key)) return null;
        return LegacyTextures.getTexture(manager, key);
    }

    // 26.3's remove left closing to the mod, which an old texture still does. A host texture has no old owner to
    // close it, so the manager releases it here, and the mod's later close of the returned view does nothing.
    @Override
    public LegacyAbstractTexture remove(Object id) {
        LegacyAbstractTexture removed = get(id);
        if (removed != null) LegacyTextures.forget(manager, (Identifier) id);
        return removed;
    }

    // A read-only snapshot of the ids. Each texture is read only when asked for, because reading a host texture loads it.
    @Override
    public Set<Entry<Identifier, LegacyAbstractTexture>> entrySet() {
        Set<Entry<Identifier, LegacyAbstractTexture>> snapshot = new LinkedHashSet<>();
        for (Identifier id : List.copyOf(entries.keySet())) snapshot.add(new LazyEntry(id));
        return Collections.unmodifiableSet(snapshot);
    }

    private final class LazyEntry implements Entry<Identifier, LegacyAbstractTexture> {

        private final Identifier id;

        LazyEntry(Identifier id) {
            this.id = id;
        }

        @Override
        public Identifier getKey() {
            return id;
        }

        @Override
        public LegacyAbstractTexture getValue() {
            return get(id);
        }

        @Override
        public LegacyAbstractTexture setValue(LegacyAbstractTexture value) {
            throw new UnsupportedOperationException("26.4 keeps textures as providers; register the texture instead");
        }
    }
}
