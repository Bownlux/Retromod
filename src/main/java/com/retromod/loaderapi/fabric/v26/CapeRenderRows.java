/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RedirectKey;
import com.retromod.core.RetromodTransformer;
import com.retromod.loaderapi.LoaderApiRegistration;
import com.retromod.shim.common.RebuiltApiClasses;

/** Registers batch D5's old cape callback, which took the player where 26.x passes the player's render state. */
public final class CapeRenderRows {

    static final String CAPE = "net/fabricmc/fabric/api/client/rendering/v1/LivingEntityFeatureRenderEvents$AllowCapeRender";
    static final String HELPER = RebuiltApiClasses.ROOT + "fabric/client/rendering/LegacyCapeRender";
    static final String OLD_CAPE = HELPER + "$AllowCapeRender";
    static final String OLD_DESC = "(Lnet/minecraft/client/player/AbstractClientPlayer;)Z";
    /** 1.21.2 passed the player's render state instead of the player. */
    static final String FIRST_WITH_RENDER_STATE = "1.21.2";

    private CapeRenderRows() {}

    public static void register(LoaderApiRegistration registration) {
        FabricApi26Rows.shipRebuilt(registration, HELPER);
        RetromodTransformer transformer = registration.transformer();

        // An old callback class implements the rebuilt callback, whose host method finds the player and asks the old one.
        registration.replaceImplementedInterfaceForModsBefore(CAPE, OLD_CAPE, FIRST_WITH_RENDER_STATE);
        // An old lambda is built as the rebuilt callback, and an old call reaches the old method through a helper. Both sit on
        // one key, which a single claim keeps together.
        registration.claim(RedirectKey.method(CAPE, "allowCapeRender", OLD_DESC));
        transformer.registerLambdaAdapter(CAPE, "allowCapeRender", OLD_DESC, new RetromodTransformer.LambdaAdapter(OLD_CAPE,
                "allowCapeRender", OLD_DESC, HELPER, "wrap", "(L" + OLD_CAPE + ";)L" + CAPE + ";"));
        transformer.registerMethodRedirect(CAPE, "allowCapeRender", OLD_DESC, HELPER, "allowCapeRender",
                "(L" + CAPE + ";" + OLD_DESC.substring(1), true);
    }
}
