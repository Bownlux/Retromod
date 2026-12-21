/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.RetromodTransformer;
import com.retromod.shim.common.LegacyRetypedMembers264;
import com.retromod.shim.common.RebuiltApiClasses;

/** NeoForge 26.3's fluid type reads on fluid resources and its boat hooks, on NeoForge 26.4, which names fluids by holder. */
final class LegacyNeoForgeLinkGaps264 {

    static final String RESOURCE = "net/neoforged/neoforge/transfer/fluid/FluidResource";
    static final String TYPE = RebuiltApiClasses.ROOT + "neoforge/fluids/LegacyFluidType";
    static final String HOLDERS = RebuiltApiClasses.ROOT + "neoforge/fluids/LegacyFluidHolders264";

    private LegacyNeoForgeLinkGaps264() {}

    static void register(RetromodTransformer t) {
        // An old boat's fluid state and fluid type overrides answer the holder hook, and their super calls reach it.
        LegacyRetypedMembers264.registerNeoForge(t);
        String lResource = "L" + RESOURCE + ";";
        String lType = "L" + TYPE + ";";
        // A call compiled against 26.3 names NeoForge's type until the class redirect rewrites it, so both spellings register.
        for (String oldType : new String[] {"Lnet/neoforged/neoforge/fluids/FluidType;", lType}) {
            t.registerMethodRedirect(RESOURCE, "getFluidType", "()" + oldType, HOLDERS, "getFluidType",
                    "(" + lResource + ")" + lType, true);
            t.registerMethodRedirect(RESOURCE, "is", "(" + oldType + ")Z", HOLDERS, "is", "(" + lResource + lType + ")Z", true);
        }
    }
}
