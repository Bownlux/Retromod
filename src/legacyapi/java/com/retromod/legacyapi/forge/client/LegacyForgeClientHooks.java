/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.forge.client;

/** Forge 1.20.1 {@code ForgeHooksClient} and NeoForge 1.21.1 {@code ClientHooks} reads that newer hosts removed, with their old answers. */
public final class LegacyForgeClientHooks {

    // The hosts without the hook (checked on 1.21.11, 26.2 and 26.3) draw the GUI with one fixed orthographic projection
    // from 1000 to 11000. That is also the old value with no layered screen open; a layered screen no longer pushes it back.
    private static final float GUI_FAR_PLANE = 11000.0F;

    private LegacyForgeClientHooks() {}

    /** The far plane of the GUI projection, which old mods pass to an orthographic projection of their own. */
    public static float getGuiFarPlane() {
        return GUI_FAR_PLANE;
    }
}
