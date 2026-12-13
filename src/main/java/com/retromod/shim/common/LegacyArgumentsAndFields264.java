/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

import java.util.List;

/** 26.4 repairs for old item argument subclasses, build contexts kept as providers, dye color and block sound fields, and the sky target. */
final class LegacyArgumentsAndFields264 {

    private static final String MC = "net/minecraft/";
    private static final String COMMANDS = RebuiltApiClasses.ROOT + "minecraft/commands/";
    static final String ITEM_ARGUMENT = COMMANDS + "LegacyItemArgument";
    static final String PROVIDER_CONTEXT = COMMANDS + "LegacyProviderBuildContext";
    static final String LOOKUPS = COMMANDS + "LegacyBuildContextLookups264";
    static final String DYE_COLORS = RebuiltApiClasses.ROOT + "minecraft/world/item/LegacyDyeColors";
    static final String SOUND_TYPES = RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacySoundTypes264";
    static final String SKY_TARGET = RebuiltApiClasses.ROOT + "minecraft/client/renderer/LegacySkyTarget264";
    private static final String BUILD_CONTEXT = MC + "commands/CommandBuildContext";
    private static final String PROVIDER = MC + "core/HolderLookup$Provider";
    private static final String KEY = "Lnet/minecraft/resources/ResourceKey;";

    private LegacyArgumentsAndFields264() {}

    /** Registers outside the host-code window: every target is a helper compiled against 26.4's shapes. */
    static void register(RetromodTransformer t) {
        registerItemArguments(t);
        registerProviderContexts(t);
        registerDyeColorFields(t);
        registerBlockSoundField(t);
        registerSkyTarget(t);
    }

    // 26.4 made ItemArgument a serializable argument with a private constructor; an old subclass extends 26.3's rebuilt on top.
    private static void registerItemArguments(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, ITEM_ARGUMENT);
        t.registerSuperclassRebase(MC + "commands/arguments/item/ItemArgument", ITEM_ARGUMENT);
    }

    // A 26.3 build context was a registry provider; a mod's own context class still has the provider's methods and stays one.
    private static void registerProviderContexts(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, PROVIDER_CONTEXT);
        t.registerInterfaceReplacement(BUILD_CONTEXT, PROVIDER_CONTEXT);
        t.limitInterfaceReplacementToModsBefore(BUILD_CONTEXT, "26.4");
        // Provider calls an old mod makes on 26.4's own build context read the running registries.
        RebuiltApiClasses.registerTree(t, LOOKUPS);
        String[][] calls = {
            {PROVIDER, "lookup", "(" + KEY + ")Ljava/util/Optional;"},
            {BUILD_CONTEXT, "lookup", "(" + KEY + ")Ljava/util/Optional;"},
            {PROVIDER, "listRegistryKeys", "()Ljava/util/stream/Stream;"},
            {BUILD_CONTEXT, "listRegistryKeys", "()Ljava/util/stream/Stream;"},
            // The build context's own lookupOrThrow already reads the running registries when used.
            {PROVIDER, "lookupOrThrow", "(" + KEY + ")Lnet/minecraft/core/HolderLookup$RegistryLookup;"},
        };
        for (String[] call : calls) {
            String helperDesc = "(Ljava/lang/Object;" + call[2].substring(1);
            // 26.4's provider still has these methods, so a super call to one keeps reaching the host's own.
            if (call[0].equals(PROVIDER)) {
                t.registerWrappingMethodRedirect(call[0], call[1], call[2], LOOKUPS, call[1], helperDesc);
            } else {
                t.registerMethodRedirect(call[0], call[1], call[2], LOOKUPS, call[1], helperDesc, true);
            }
            t.limitRedirectToModsBefore(call[0], call[1], call[2], "26.4");
            // Only mods that name the build context, by its Mojang or intermediary name, can hold one as a provider.
            t.limitRedirectToModsNaming(call[0], call[1], call[2], List.of(BUILD_CONTEXT, "net/minecraft/class_7157"));
        }
    }

    // The colors went to tables keyed by dye; a write is kept for the old reads, as Polytone's recolors read them back.
    private static void registerDyeColorFields(RetromodTransformer t) {
        String dye = MC + "world/item/DyeColor";
        String[][] fields = {
            {"textureDiffuseColor", "setTextureDiffuseColor"}, {"fireworkColor", "setFireworkColor"}, {"textColor", "setTextColor"},
        };
        for (String[] field : fields) {
            t.registerTypedFieldStaticBridge(dye, field[0], "I", DYE_COLORS, field[0], "(L" + dye + ";)I", field[1], "(L" + dye + ";I)V");
        }
    }

    // A block keeps a sound set key where its sound type was; the rebuilt sound type stands for it, both ways.
    private static void registerBlockSoundField(RetromodTransformer t) {
        String behaviour = MC + "world/level/block/state/BlockBehaviour";
        String legacySound = RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacySoundType";
        RebuiltApiClasses.registerTree(t, SOUND_TYPES);
        // A field access compiled against 26.3 names the old class until the class move rewrites it, so both spellings register.
        // Mods name the field on Block as often as on BlockBehaviour, and the hierarchy may be unknown offline.
        for (String owner : new String[] {behaviour, MC + "world/level/block/Block"}) {
            for (String desc : new String[] {"Lnet/minecraft/world/level/block/SoundType;", "L" + legacySound + ";"}) {
                t.registerTypedFieldStaticBridge(owner, "soundType", desc, SOUND_TYPES, "blockSoundType",
                        "(L" + behaviour + ";)L" + legacySound + ";", "setBlockSoundType", "(L" + behaviour + ";L" + legacySound + ";)V");
            }
        }
    }

    // The sky renderer lost its own target; the sky draws into the game renderer's main target.
    private static void registerSkyTarget(RetromodTransformer t) {
        String sky = MC + "client/renderer/SkyRenderer";
        String target = "Lcom/mojang/blaze3d/pipeline/RenderTarget;";
        RebuiltApiClasses.registerTree(t, SKY_TARGET);
        t.registerTypedFieldStaticBridge(sky, "renderTarget", target, SKY_TARGET, "renderTarget", "(L" + sky + ";)" + target,
                "setRenderTarget", "(L" + sky + ";" + target + ")V");
    }
}
