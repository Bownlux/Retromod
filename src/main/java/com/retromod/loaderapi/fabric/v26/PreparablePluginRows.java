/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RedirectKey;
import com.retromod.core.RetromodTransformer;
import com.retromod.loaderapi.LoaderApiRegistration;

/** Registers batch D5's preparable model loading plugin: the renamed plugin method and the data loader 26.x reshaped. */
public final class PreparablePluginRows {

    static final String PREPARABLE = "net/fabricmc/fabric/api/client/model/loading/v1/PreparableModelLoadingPlugin";
    static final String DATA_LOADER = PREPARABLE + "$DataLoader";
    static final String HELPER = ModelRenderRows.MODEL + "LegacyPreparablePlugins";
    static final String OLD_PLUGIN = HELPER + "$Plugin";
    static final String OLD_LOADER = HELPER + "$DataLoader";
    static final String INITIALIZE = "(Ljava/lang/Object;L" + ModelRenderRows.PLUGIN_CONTEXT + ";)V";
    static final String OLD_LOAD = "(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/util/concurrent/Executor;)"
            + "Ljava/util/concurrent/CompletableFuture;";

    private PreparablePluginRows() {}

    public static void register(LoaderApiRegistration registration) {
        FabricApi26Rows.shipRebuilt(registration, HELPER);
        RetromodTransformer transformer = registration.transformer();

        // An old plugin class gets initialize from its onInitializeModelLoader; a lambda or call is renamed, as for the
        // plain plugin, which 1.21.2 renamed in the same release.
        registration.replaceImplementedInterfaceForModsBefore(PREPARABLE, OLD_PLUGIN, ModelRenderRows.FIRST_WITH_INITIALIZE);
        registration.redirectMethod(PREPARABLE, "onInitializeModelLoader", INITIALIZE, PREPARABLE, "initialize", INITIALIZE, false);
        transformer.registerInterfaceMethodRename(PREPARABLE, "onInitializeModelLoader", "initialize");

        // An old data loader read a resource manager; 26.x passes the reload's shared state. A class or lambda of the old
        // shape implements the rebuilt loader, whose host method hands the old one the state's resource manager. Only
        // lambdas of the old shape match, so a loader that already takes the shared state keeps the host type.
        registration.claim(RedirectKey.implemented(DATA_LOADER));
        transformer.registerInterfaceReplacement(DATA_LOADER, OLD_LOADER);
        registration.claim(RedirectKey.method(DATA_LOADER, "load", OLD_LOAD));
        transformer.registerLambdaAdapter(DATA_LOADER, "load", OLD_LOAD, new RetromodTransformer.LambdaAdapter(OLD_LOADER, "load",
                OLD_LOAD, HELPER, "wrap", "(L" + OLD_LOADER + ";)L" + DATA_LOADER + ";"));
        transformer.registerMethodRedirect(DATA_LOADER, "load", OLD_LOAD, HELPER, "load",
                "(L" + DATA_LOADER + ";" + OLD_LOAD.substring(1), true);
    }
}
