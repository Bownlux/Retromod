/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

/** Old block set, wood type, map color, cow sound and tree grower calls on 26.4's block and sound shapes. */
final class LegacyBlocks264 {

    private LegacyBlocks264() {}

    static void register(RetromodTransformer t) {
        // 26.4 merged the plain wooden set types, dropped the set and wood type registries, named block sounds by key,
        // and made cow sounds optional.
        registerWoodenSetTypes(t);
        registerSetTypes(t);
        registerWoodTypeSounds(t);
        registerWoodTypeRegistry(t);
        registerDyeMapColor(t);
        registerCowSounds(t);
        registerNamedTreeGrower(t);
    }

    private static final String SET_TYPE = "net/minecraft/world/level/block/state/properties/BlockSetType";
    private static final String WOOD_TYPE = "net/minecraft/world/level/block/state/properties/WoodType";
    private static final String BLOCK_PROPERTIES = "net/minecraft/world/level/block/state/BlockBehaviour$Properties";
    private static final String PROPERTIES_HELPERS = RebuiltApiClasses.ROOT + "minecraft/world/level/block/state/properties/";
    private static final String SOUND_TYPE = "Lnet/minecraft/world/level/block/SoundType;";
    private static final String REBUILT_SOUND_TYPE = "L" + RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacySoundType;";
    // The wooden set types 26.3 built with the default wooden sounds and settings, which 26.4 merged into DEFAULT_WOOD.
    private static final String[] PLAIN_WOODEN_SETS = {"OAK", "SPRUCE", "BIRCH", "ACACIA", "JUNGLE", "DARK_OAK", "PALE_OAK",
        "POPLAR", "MANGROVE"};

    private static void registerWoodenSetTypes(RetromodTransformer t) {
        for (String wood : PLAIN_WOODEN_SETS) {
            t.registerFieldRedirect(SET_TYPE, wood, SET_TYPE, "DEFAULT_WOOD");
        }
    }

    // A set type lost its name, its registry and its SoundType; old calls build and read it through the rebuilt helper.
    private static void registerSetTypes(RetromodTransformer t) {
        String helper = PROPERTIES_HELPERS + "LegacyBlockSetTypes";
        RebuiltApiClasses.registerTree(t, helper);
        String setType = "L" + SET_TYPE + ";";
        String settings = "Ljava/lang/String;ZZZL" + SET_TYPE + "$PressurePlateSensitivity;";
        String sounds = "Lnet/minecraft/sounds/SoundEvent;".repeat(8);
        t.registerConstructorRedirect(SET_TYPE, "(Ljava/lang/String;)V", helper, "create", "(Ljava/lang/String;)" + setType);
        // A call compiled against 26.3 names the old class until the class move rewrites it, so both spellings register.
        for (String sound : new String[] {SOUND_TYPE, REBUILT_SOUND_TYPE}) {
            t.registerConstructorRedirect(SET_TYPE, "(" + settings + sound + sounds + ")V", helper, "create",
                    "(" + settings + REBUILT_SOUND_TYPE + sounds + ")" + setType);
            // 1.20.1's constructor, which had only hand opening and no sensitivity.
            t.registerConstructorRedirect(SET_TYPE, "(Ljava/lang/String;Z" + sound + sounds + ")V", helper, "create",
                    "(Ljava/lang/String;Z" + REBUILT_SOUND_TYPE + sounds + ")" + setType);
            t.registerMethodRedirect(SET_TYPE, "soundType", "()" + sound, helper, "soundType",
                    "(" + setType + ")" + REBUILT_SOUND_TYPE, true);
        }
        t.registerMethodRedirect(SET_TYPE, "name", "()Ljava/lang/String;", helper, "name",
                "(" + setType + ")Ljava/lang/String;", true);
        registerRegistry(t, SET_TYPE, helper);
    }

    // WoodType kept its name but lost its registry; only that part is rebuilt.
    private static void registerWoodTypeRegistry(RetromodTransformer t) {
        String helper = PROPERTIES_HELPERS + "LegacyWoodTypeRegistry";
        RebuiltApiClasses.registerTree(t, helper);
        registerRegistry(t, WOOD_TYPE, helper);
    }

    // register() records the type and hands it back; values() and CODEC read what every mod recorded.
    private static void registerRegistry(RetromodTransformer t, String owner, String helper) {
        String type = "L" + owner + ";";
        t.registerMethodRedirect(owner, "register", "(" + type + ")" + type, helper, "register", "(" + type + ")" + type);
        t.registerMethodRedirect(owner, "values", "()Ljava/util/stream/Stream;", helper, "values", "()Ljava/util/stream/Stream;");
        t.registerStandInStaticFieldBridge(owner, "CODEC", helper, "codec", "()Lcom/mojang/serialization/Codec;");
    }

    // A wood names its block and hanging sign sounds by sound set key; the old calls go through the rebuilt SoundType.
    private static void registerWoodTypeSounds(RetromodTransformer t) {
        String helper = RebuiltApiClasses.ROOT + "minecraft/world/level/block/state/properties/LegacyWoodTypes";
        RebuiltApiClasses.registerTree(t, helper);
        String rebuilt = "L" + RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacySoundType;";
        String wood = "L" + WOOD_TYPE + ";";
        String gateSounds = "Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundEvent;";
        // A call compiled against 26.3 names the old class until the class move rewrites it, so both spellings register.
        for (String sound : new String[] {"Lnet/minecraft/world/level/block/SoundType;", rebuilt}) {
            t.registerConstructorRedirect(WOOD_TYPE, "(Ljava/lang/String;L" + SET_TYPE + ";" + sound + sound + gateSounds + ")V",
                    helper, "create", "(Ljava/lang/String;L" + SET_TYPE + ";" + rebuilt + rebuilt + gateSounds + ")" + wood);
            for (String getter : new String[] {"soundType", "hangingSignSoundType"}) {
                t.registerMethodRedirect(WOOD_TYPE, getter, "()" + sound, helper, getter, "(" + wood + ")" + rebuilt, true);
            }
        }
    }

    // Properties.mapColor(DyeColor) is gone; the dye's map color comes from 26.4's table keyed by dye.
    private static void registerDyeMapColor(RetromodTransformer t) {
        String helper = RebuiltApiClasses.ROOT + "minecraft/world/level/block/state/LegacyBlockProperties264";
        RebuiltApiClasses.registerTree(t, helper);
        String dye = "Lnet/minecraft/world/item/DyeColor;";
        String properties = "L" + BLOCK_PROPERTIES + ";";
        t.registerMethodRedirect(BLOCK_PROPERTIES, "mapColor", "(" + dye + ")" + properties, helper, "mapColor",
                "(" + properties + dye + ")" + properties, true);
    }

    // A cow sound variant's sounds became optional; an old read gets the holder, or silence where the variant has none.
    private static void registerCowSounds(RetromodTransformer t) {
        String variant = "net/minecraft/world/entity/animal/cow/CowSoundVariant";
        String helper = RebuiltApiClasses.ROOT + "minecraft/world/entity/animal/cow/LegacyCowSoundVariant";
        RebuiltApiClasses.registerTree(t, helper);
        for (String sound : new String[] {"ambientSound", "hurtSound", "deathSound", "stepSound"}) {
            t.registerMethodRedirect(variant, sound, "()Lnet/minecraft/core/Holder;", helper, sound,
                    "(L" + variant + ";)Lnet/minecraft/core/Holder;", true);
        }
    }

    // TreeGrower lost its name; a 26.3 mod's named constructor builds through the rebuilt grower helper.
    private static void registerNamedTreeGrower(RetromodTransformer t) {
        String grower = "net/minecraft/world/level/block/grower/TreeGrower";
        String helper = RebuiltApiClasses.ROOT + "minecraft/world/level/block/grower/LegacyTreeGrowers";
        RebuiltApiClasses.registerTree(t, helper);
        String list = "Lnet/minecraft/util/random/WeightedList;";
        String named = "(Ljava/lang/String;" + list + list + list + "Lnet/minecraft/resources/ResourceKey;)";
        t.registerConstructorRedirect(grower, named + "V", helper, "create", named + "L" + grower + ";");
    }
}
