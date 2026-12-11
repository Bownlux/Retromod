/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Keeps 26.3 particle layers, baby models, equipment, map and first-person draws, and fog setup working on 26.4. */
final class LegacyRendererCalls264 {

    static final String PARTICLES = RebuiltApiClasses.ROOT + "minecraft/client/particle/LegacyParticleLayers";
    static final String FOG = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyFogCalls";
    static final String FIRST_PERSON = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyFirstPersonCalls";
    static final String BABY = RebuiltApiClasses.ROOT + "minecraft/client/model/LegacyBabyModelTransform";
    static final String STATISTICS = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacyLevelStatistics";
    static final String LAYER = "net/minecraft/client/particle/SingleQuadParticle$Layer";
    static final String EQUIPMENT = "net/minecraft/client/renderer/entity/layers/EquipmentLayerRenderer";
    static final String FOG_RENDERER = "net/minecraft/client/renderer/fog/FogRenderer";
    static final String PIPELINE = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;";
    // A call compiled against 26.3 names the moved pipeline class; after the move back it names the restored one.
    private static final String[] PIPELINES = {"Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;", PIPELINE};

    private LegacyRendererCalls264() {}

    static void register(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, PARTICLES);
        RebuiltApiClasses.registerTree(t, FOG);
        RebuiltApiClasses.registerTree(t, FIRST_PERSON);
        registerParticleLayers(t);
        registerFirstPerson(t);
        // 26.4 builds babies from their own models; an old adult model still shrinks into its baby the 26.3 way.
        RebuiltApiClasses.registerTree(t, BABY);
        t.registerClassRedirect("net/minecraft/client/model/BabyModelTransform", BABY);
        // The section statistics became labeled facts for the debug screen; an old read gets them as one line.
        RebuiltApiClasses.registerTree(t, STATISTICS);
        String extractor = "net/minecraft/client/renderer/extract/LevelExtractor";
        t.registerMethodRedirect(extractor, "sectionStatistics", "()Ljava/lang/String;", STATISTICS, "sectionStatistics",
                "(L" + extractor + ";)Ljava/lang/String;", true);
        // renderLayers now returns how many layers it drew; an old void call drops that count.
        String head = "(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;"
                + "Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;"
                + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;I";
        for (String tail : new String[] {"I)", "Lnet/minecraft/resources/Identifier;II)"}) {
            t.registerMethodRedirect(EQUIPMENT, "renderLayers", head + tail + "V", EQUIPMENT, "renderLayers", head + tail + "I");
        }
        // setupFog now takes whether a boss darkens the world, which 26.3 read from the boss bar itself.
        String fogArgs = "Lnet/minecraft/client/Camera;ILnet/minecraft/client/DeltaTracker;FLnet/minecraft/client/multiplayer/ClientLevel;";
        String fogData = "Lnet/minecraft/client/renderer/fog/FogData;";
        t.registerMethodRedirect(FOG_RENDERER, "setupFog", "(" + fogArgs + ")" + fogData, FOG, "setupFog",
                "(L" + FOG_RENDERER + ";" + fogArgs + ")" + fogData, true);
    }

    // First-person and map draws were renamed from render to submit; the spear attack lost an arm it never read.
    private static void registerFirstPerson(RetromodTransformer t) {
        String pose = "Lcom/mojang/blaze3d/vertex/PoseStack;";
        String collector = "Lnet/minecraft/client/renderer/SubmitNodeCollector;";
        String arm = "Lnet/minecraft/world/entity/HumanoidArm;";
        String player = "Lnet/minecraft/client/renderer/state/level/PlayerRenderState;";
        String map = "net/minecraft/client/renderer/MapRenderer";
        String mapDesc = "(Lnet/minecraft/client/renderer/state/MapRenderState;" + pose + collector + "ZI)V";
        t.registerMethodRedirect(map, "render", mapDesc, map, "submit", mapDesc);
        t.registerArgDropMethodRedirect("net/minecraft/client/model/effects/SpearAnimations", "firstPersonAttack",
                "(F" + pose + "I" + arm + ")V", "net/minecraft/client/model/effects/SpearAnimations", "firstPersonAttack",
                "(F" + pose + "I)V");
        // The two hand draws are private on both hosts. A mod widened the old names, so a helper calls the new ones.
        String hands = "net/minecraft/client/renderer/FirstPersonHandsAndItemsRenderer";
        String object = "Ljava/lang/Object;";
        t.registerMethodRedirect(hands, "renderMapHand", "(" + pose + collector + "I" + arm + player + ")V", FIRST_PERSON,
                "renderMapHand", "(" + object + object + object + "I" + object + object + ")V", true);
        t.registerMethodRedirect(hands, "renderPlayerArm", "(" + pose + collector + "IFF" + arm + player + ")V", FIRST_PERSON,
                "renderPlayerArm", "(" + object + object + object + "IFF" + object + object + ")V", true);
    }

    // A layer asks for a pipeline per transparency stage; the old one-pipeline layer answers plain draws only, as on 26.3.
    private static void registerParticleLayers(RetromodTransformer t) {
        String id = "Lnet/minecraft/resources/Identifier;";
        String layer = "L" + LAYER + ";";
        for (String pipeline : PIPELINES) {
            t.registerConstructorRedirect(LAYER, "(Z" + id + pipeline + ")V", PARTICLES, "layer", "(Z" + id + PIPELINE + ")" + layer);
            t.registerMethodRedirect(LAYER, "pipeline", "()" + pipeline, PARTICLES, "pipeline", "(" + layer + ")" + PIPELINE, true);
        }
    }
}
