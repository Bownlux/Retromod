/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.RebuiltApiClasses;

/** Old NeoForge permission resolvers, which take the player, on NeoForge 26.4.1, which hands them a permission set supplier. */
final class LegacyNeoForgePermissions2641 {

    static final String FIRST_HOST = "26.4.1";
    static final String RESOLVER = "net/neoforged/neoforge/server/permission/nodes/PermissionNode$PermissionResolver";
    static final String RESOLVERS = RebuiltApiClasses.ROOT + "neoforge/server/permission/LegacyPermissionResolvers";
    static final String PLAYER_RESOLVER = RESOLVERS + "$PlayerResolver";
    static final String CONTEXT = "[Lnet/neoforged/neoforge/server/permission/nodes/PermissionDynamicContext;";
    static final String OLD_RESOLVE = "(Lnet/minecraft/server/level/ServerPlayer;Ljava/util/UUID;" + CONTEXT + ")Ljava/lang/Object;";
    static final String NEW_RESOLVE = "(Lnet/minecraft/server/permissions/PermissionSetSupplier;Ljava/util/UUID;" + CONTEXT + ")Ljava/lang/Object;";

    private LegacyNeoForgePermissions2641() {}

    /** Registers the resolver bridge where the host's resolver no longer takes a player; returns whether it did. */
    static boolean register(RetromodTransformer t, LegacyNeoForgeBeta34.Forms forms) {
        // Unreadable, the target decides: the newest NeoForge build for 26.4 still takes the player, the newest for 26.4.1 does not.
        boolean takesSupplier = forms.read(RESOLVER) == null
                ? RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, FIRST_HOST) >= 0
                : forms.lacks(RESOLVER, "resolve", OLD_RESOLVE);
        if (!takesSupplier) return false;
        RebuiltApiClasses.registerTree(t, RESOLVERS);
        // A resolver lambda is built as the old player shape and wrapped in one that hands it the supplier's player, as
        // 26.4.1's own handler reads it. Every corpus mod writes its resolvers as lambdas.
        t.registerLambdaAdapter(RESOLVER, "resolve", OLD_RESOLVE, new RetromodTransformer.LambdaAdapter(PLAYER_RESOLVER,
                "resolve", OLD_RESOLVE, RESOLVERS, "resolver", "(L" + PLAYER_RESOLVER + ";)L" + RESOLVER + ";"));
        return true;
    }
}
