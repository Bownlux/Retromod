/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.registries;

import com.mojang.serialization.MapCodec;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.resources.Identifier;

/** NeoForge 26.3's {@code RegisterSpecialModelRendererEvent}, posted while NeoForge 26.4 fills the special model renderer type registry. */
public class LegacySpecialModelRenderersEvent extends LegacyRegistryEvent {

    LegacySpecialModelRenderersEvent() {}

    /** {@code register(id, codec)}. */
    public void register(Identifier id, MapCodec<?> codec) {
        add(ClientRegistries.SPECIAL_MODEL_RENDERER_TYPE, id, codec);
    }
}
