// Compile-only stub of a NeoForge 26.4 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.client.registries;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;

public final class NeoForgeClientRegistries {
    public static final class Keys {
        public static final ResourceKey<Registry<MapCodec<?>>> BLOCK_STATE_MODEL_DISPATCHER_TYPE = null;
        public static final ResourceKey<Registry<MapCodec<?>>> BLOCK_STATE_MODEL_TYPE = null;
        public static final ResourceKey<Registry<net.neoforged.neoforge.client.model.UnbakedModelLoader<?>>> UNBAKED_MODEL_LOADER = null;
        public static final ResourceKey<Registry<net.neoforged.neoforge.client.CustomCloudsRenderer>> CUSTOM_CLOUDS_RENDERER = null;
        public static final ResourceKey<Registry<net.neoforged.neoforge.client.CustomSkyboxRenderer>> CUSTOM_SKYBOX_RENDERER = null;
        public static final ResourceKey<Registry<net.neoforged.neoforge.client.CustomWeatherEffectRenderer>> CUSTOM_WEATHER_EFFECT_RENDERER = null;
    }
}
