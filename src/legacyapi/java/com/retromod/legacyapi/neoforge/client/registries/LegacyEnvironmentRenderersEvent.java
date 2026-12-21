/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.registries;

import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.CustomCloudsRenderer;
import net.neoforged.neoforge.client.CustomSkyboxRenderer;
import net.neoforged.neoforge.client.CustomWeatherEffectRenderer;
import net.neoforged.neoforge.client.registries.NeoForgeClientRegistries;

/** NeoForge 26.3's {@code RegisterCustomEnvironmentEffectRendererEvent}, whose renderers go into three 26.4 registries. */
public class LegacyEnvironmentRenderersEvent extends LegacyRegistryEvent {

    LegacyEnvironmentRenderersEvent() {}

    /** {@code registerCloudRenderer(id, renderer)}. */
    public void registerCloudRenderer(Identifier id, CustomCloudsRenderer renderer) {
        add(NeoForgeClientRegistries.Keys.CUSTOM_CLOUDS_RENDERER, id, renderer);
    }

    /** {@code registerSkyboxRenderer(id, renderer)}. */
    public void registerSkyboxRenderer(Identifier id, CustomSkyboxRenderer renderer) {
        add(NeoForgeClientRegistries.Keys.CUSTOM_SKYBOX_RENDERER, id, renderer);
    }

    /** {@code registerWeatherEffectRenderer(id, renderer)}. */
    public void registerWeatherEffectRenderer(Identifier id, CustomWeatherEffectRenderer renderer) {
        add(NeoForgeClientRegistries.Keys.CUSTOM_WEATHER_EFFECT_RENDERER, id, renderer);
    }
}
