/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** The 26.4 repairs for old low-level client rendering: GL calls, registrations, textures, vertices, GUI states and fog. */
final class LegacyRenderLowLevel264 {

    private LegacyRenderLowLevel264() {}

    static void register(RetromodTransformer t) {
        LegacyRendererRegistrations264.register(t);
        LegacyGlStateManager264.register(t);
        LegacyTextureCalls264.register(t);
        LegacyFluidOutput264.register(t);
        LegacyGuiRenderStates264.register(t);
        LegacyItemModelMappers264.register(t);
        LegacyVertex264.register(t);
        LegacyRendererCalls264.register(t);
    }
}
