/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.VersionShim;
import com.retromod.shim.common.LegacyOverrides264Adapter;
import com.retromod.shim.common.Mc26_3To26_4CoreMoves;

/** NeoForge 26.3 to 26.4: the vanilla moves and rebuilt members in {@link Mc26_3To26_4CoreMoves}. */
public class NeoForge_26_3_to_26_4 implements VersionShim {

    @Override
    public String getShimName() {
        return "NeoForge 26.3 to 26.4";
    }

    @Override
    public String getSourceVersion() {
        return "26.3";
    }

    @Override
    public String getTargetVersion() {
        return "26.4";
    }

    @Override
    public String getModLoaderType() {
        return "neoforge";
    }

    @Override
    public void registerRedirects(RetromodTransformer transformer) {
        Mc26_3To26_4CoreMoves.register(transformer);
        // Mixins of what NeoForge 26.4 removed may use these bridges too, as with the vanilla ones above.
        transformer.registerAlsoForMixins(() -> registerNeoForge(transformer));
    }

    private static void registerNeoForge(RetromodTransformer transformer) {
        LegacyNeoForgeClientRegistries264.register(transformer);
        LegacyNeoForgePipelines264.register(transformer);
        LegacyNeoForgeFluids264.register(transformer);
        LegacyNeoForgeTrackers264.register(transformer);
        LegacyScreenRenderEvents264.register(transformer);
        LegacyOverrides264Adapter.registerLevelSounds(transformer);
        LegacyNeoForgeLinkGaps264.register(transformer);
        LegacyNeoForgeGui264.register(transformer);
        transformer.registerAlsoForHostCode(() -> {
            LegacyNeoForge264Bridge.register(transformer);
            LegacyNeoForgeClient264.register(transformer);
            // NeoForge 26.4.0.34 and later builds renamed or reshaped more; 26.4.0.0 registers nothing here.
            LegacyNeoForgeBeta34.register(transformer);
        });
    }
}
