/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.registries;

import com.mojang.serialization.MapCodec;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.resources.Identifier;

/** NeoForge 26.3's {@code RegisterSpriteSourcesEvent}, posted while NeoForge 26.4 fills the sprite source type registry. */
public class LegacySpriteSourcesEvent extends LegacyRegistryEvent {

    LegacySpriteSourcesEvent() {}

    /** {@code register(id, codec)}. */
    public void register(Identifier id, MapCodec<?> codec) {
        add(ClientRegistries.SPRITE_SOURCE_TYPE, id, codec);
    }
}
