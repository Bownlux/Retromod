/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.VersionShim;
import com.retromod.shim.common.Mc26_3To26_4CoreMoves;

/** Forge 26.3 to 26.4: the vanilla moves and rebuilt members in {@link Mc26_3To26_4CoreMoves}, and Forge 67's removals. */
public class Forge_26_3_to_26_4 implements VersionShim {

    @Override
    public String getShimName() {
        return "Forge 26.3 to 26.4";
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
        return "forge";
    }

    @Override
    public void registerRedirects(RetromodTransformer transformer) {
        Mc26_3To26_4CoreMoves.register(transformer);
        // Retromod's rebuilt Forge classes call the removed context getters too, so they take the same bridges.
        transformer.registerAlsoForHostCode(() -> LegacyForge264Bridge.register(transformer));
    }
}
