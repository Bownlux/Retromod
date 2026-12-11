/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RedirectKey;
import com.retromod.core.RetromodVersion;
import com.retromod.loaderapi.LoaderApiRegistration;

import java.util.List;

/** Registers batch H4: Fabric API members 26.4 removed that older mods and mods built for 26.1 to 26.3 call. */
public final class Host264Rows {

    /** The first host without these members. */
    static final String FIRST_HOST = "26.4";

    /** Compiled helpers that redirected calls land on. */
    public static final List<String> HELPERS = List.of(
            "com/retromod/loaderapi/fabric/v26/render/LegacyRendererRegistries");

    private Host264Rows() {}

    /** Registers the helper owners on 26.4 and newer; the call rows come from the rename table. */
    public static void register(LoaderApiRegistration registration, String host) {
        // Older hosts still have the Fabric API members, so nothing of this batch registers there.
        if (RetromodVersion.compareMcVersions(host, FIRST_HOST) < 0) return;
        for (String helper : HELPERS) {
            registration.claim(RedirectKey.type(helper));
            registration.transformer().registerClassOwner(helper);
        }
    }
}
