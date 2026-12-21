/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RedirectKey;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.core.SyntheticEmbedder;
import com.retromod.loaderapi.LoaderApiRegistration;
import com.retromod.loaderapi.fabric.v26.synth.HostSamSpec;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec;

import java.util.ArrayList;
import java.util.List;

/** Registers batch S3's level half: 26.1 to 26.3 level render contexts and callbacks on 26.4, which split the context by phase. */
public final class LevelRenderRows {

    private static final String LEVEL = "net/fabricmc/fabric/api/client/rendering/v1/level/";
    static final String EVENTS = LEVEL + "LevelRenderEvents$";
    static final String LEVEL_CONTEXT = LEVEL + "LevelRenderContext";
    static final String SUBMIT_CONTEXT = LEVEL + "LevelSubmitContext";
    static final String TERRAIN_CONTEXT = LEVEL + "LevelTerrainRenderContext";
    static final String PASS_CONTEXT = LEVEL + "LevelRenderPassRenderContext";
    static final String TRANSLUCENT_CONTEXT = LEVEL + "LevelTranslucentRenderContext";
    static final String HELPER = "com/retromod/loaderapi/fabric/v26/render/LegacyLevelRenderEvents";
    static final String CONTEXT_POLYFILL = "com/retromod/polyfill/minecraft/LegacyWorldRenderContext";
    static final String SECTIONS = "()Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;";
    static final String FIRST_SPLIT_HOST = "26.4";
    private static final String BRIDGES = "com/retromod/loaderapi/fabric/v26/synth/";

    /** {callback, method, 26.3 context under its 26.4 name, 26.4 context} for each callback whose context 26.4 changed. */
    private static final String[][] RESHAPED = {
        // CollectSubmits, BeforeGizmos and BeforeBlockOutline take the submit context on 26.4: the class move serves them.
        {"StartMain", "startMain", TERRAIN_CONTEXT, PASS_CONTEXT},
        {"AfterOpaqueTerrain", "afterOpaqueTerrain", TERRAIN_CONTEXT, PASS_CONTEXT},
        {"AfterSolidFeatures", "afterSolidFeatures", SUBMIT_CONTEXT, PASS_CONTEXT},
        {"BeforeTranslucentTerrain", "beforeTranslucentTerrain", SUBMIT_CONTEXT, TRANSLUCENT_CONTEXT},
        {"AfterTranslucentTerrain", "afterTranslucentTerrain", SUBMIT_CONTEXT, TRANSLUCENT_CONTEXT},
        {"AfterTranslucentFeatures", "afterTranslucentFeatures", SUBMIT_CONTEXT, TRANSLUCENT_CONTEXT},
        {"EndMain", "endMain", SUBMIT_CONTEXT, PASS_CONTEXT},
    };

    private LevelRenderRows() {}

    /** The callback specs this host needs: none before 26.4. */
    public static List<HostSamSpec> specs(String host) {
        List<HostSamSpec> specs = new ArrayList<>();
        if (RetromodVersion.compareMcVersions(host, FIRST_SPLIT_HOST) < 0) return specs;
        for (String[] row : RESHAPED) {
            String type = EVENTS + row[0];
            String oldDesc = "(L" + row[2] + ";)V";
            // Fabric API passes one context object for every phase, so the bridge casts it to the 26.3 type.
            specs.add(new HostSamSpec(List.of(type), type, row[1], oldDesc, row[1], "(L" + row[3] + ";)V",
                    SamBridgeSpec.passThrough(oldDesc), BRIDGES + "Level" + row[0] + "264Bridge",
                    new HostSamSpec.Target(HELPER, row[1], "(Ljava/lang/Object;Ljava/lang/Object;)V")));
        }
        return specs;
    }

    /** Registers the context move, its sections and the reshaped callbacks on 26.4 and newer hosts. */
    public static void register(LoaderApiRegistration registration, String host) {
        if (RetromodVersion.compareMcVersions(host, FIRST_SPLIT_HOST) < 0) return;
        RetromodTransformer transformer = registration.transformer();
        // The level context is not claimed: the Minecraft side keys its redirects for old mods on it.
        transformer.registerClassRedirect(LEVEL_CONTEXT, SUBMIT_CONTEXT);
        // The submit context has no sections, but the one context object Fabric API passes does.
        registration.claim(RedirectKey.type(CONTEXT_POLYFILL));
        SyntheticEmbedder.registerClassResource(transformer, CONTEXT_POLYFILL, LevelRenderRows.class);
        for (String owner : List.of(LEVEL_CONTEXT, SUBMIT_CONTEXT)) {
            registration.redirectMethod(owner, "sectionsToRender", SECTIONS, CONTEXT_POLYFILL, "sectionsToRender",
                    "(Ljava/lang/Object;)Ljava/lang/Object;", true);
        }
        for (HostSamSpec spec : specs(host)) spec.register(registration);
        registration.claim(RedirectKey.type(HELPER));
        transformer.registerClassOwner(HELPER);
    }
}
