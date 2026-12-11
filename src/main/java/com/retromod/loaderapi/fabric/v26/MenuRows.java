/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RedirectKey;
import com.retromod.loaderapi.LoaderApiRegistration;

/** Registers batch M1's helper owner: the old screen handler and screen registries; the call rows come from the rename table. */
public final class MenuRows {

    static final String MENUS = "com/retromod/loaderapi/fabric/v26/menu/LegacyMenus";

    private MenuRows() {}

    /** Claims the helper the M1 rows call, and marks it a class for calls written as interface calls. */
    public static void register(LoaderApiRegistration registration) {
        registration.claim(RedirectKey.type(MENUS));
        registration.transformer().registerClassOwner(MENUS);
    }
}
