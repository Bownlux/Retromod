/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.registries;

import com.mojang.serialization.MapCodec;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.registries.NeoForgeClientRegistries;

/** NeoForge 26.3's {@code RegisterBlockStateModels}, whose types go into NeoForge 26.4's two block state model registries. */
public class LegacyBlockStateModelsEvent extends LegacyRegistryEvent {

    LegacyBlockStateModelsEvent() {}

    /** {@code registerModel(id, codec)}: a custom unbaked block state model type. */
    public void registerModel(Identifier id, MapCodec<?> codec) {
        add(NeoForgeClientRegistries.Keys.BLOCK_STATE_MODEL_TYPE, id, codec);
    }

    /** {@code registerDefinition(id, codec)}: a custom block model definition type. */
    public void registerDefinition(Identifier id, MapCodec<?> codec) {
        add(NeoForgeClientRegistries.Keys.BLOCK_STATE_MODEL_DISPATCHER_TYPE, id, codec);
    }
}
