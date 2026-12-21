/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.registries;

import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.model.UnbakedModelLoader;
import net.neoforged.neoforge.client.registries.NeoForgeClientRegistries;

/** NeoForge 26.3's {@code ModelEvent.RegisterLoaders}, posted while NeoForge 26.4 fills the model loader registry. */
public class LegacyModelLoadersEvent extends LegacyRegistryEvent {

    LegacyModelLoadersEvent() {}

    /** {@code register(id, loader)}. */
    public void register(Identifier id, UnbakedModelLoader<?> loader) {
        add(NeoForgeClientRegistries.Keys.UNBAKED_MODEL_LOADER, id, loader);
    }
}
