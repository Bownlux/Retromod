/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Private fields 26.4 renamed without changing their type or role, which mods reach through mixin shadows and accessors. */
final class LegacyPrivateFieldRenames264 {

    // Owner, 26.3 name, type and 26.4 name. Each pair was read from the 26.3 and 26.4 jars: the same type, written and read by
    // the same methods, and the only field of that type in its class on both.
    static final String[][] RENAMES = {
        // The HUD's random source, which shakes the health bar and armor icons.
        {"net/minecraft/client/gui/Hud", "random", "Lnet/minecraft/util/RandomSource;", "healthExtractionRandom"},
        // The profile a login resolved, read when the player joins.
        {"net/minecraft/server/network/ServerLoginPacketListenerImpl", "authenticatedProfile", "Lcom/mojang/authlib/GameProfile;",
                "resolvedUserProfile"},
    };

    private LegacyPrivateFieldRenames264() {}

    static void register(RetromodTransformer t) {
        // A same-owner rename also renames a mixin's @Shadow and @Accessor of the field, so the mixin applies as written.
        for (String[] rename : RENAMES) {
            t.registerExactFieldRedirect(rename[0], rename[1], rename[2], rename[0], rename[3], rename[2]);
        }
    }
}
