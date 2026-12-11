/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.render.shared;

import java.util.Map;
import java.util.function.Consumer;

/** The old textures v0 {@code ClientSpriteRegistryCallback.Registry}, which collects the sprite ids an old callback asks for. */
public class LegacySpriteRegistry {

    private final Consumer<Object> ids;

    /** Old {@code Registry(Map, Consumer)}: each id goes to {@code ids}; the sprite map is not read on 26.x. */
    @SuppressWarnings("unchecked")
    public LegacySpriteRegistry(Map<?, ?> sprites, Consumer<?> ids) {
        this.ids = (Consumer<Object>) ids;
    }

    /** Old {@code register(Identifier)}. */
    public void registerLegacySprite(Object id) {
        ids.accept(id);
    }

    /** Old {@code register(TextureAtlasSprite)}: a sprite object has no id to add on 26.x, so it is passed on as it is. */
    public void registerLegacySpriteObject(Object sprite) {
        ids.accept(sprite);
    }
}
