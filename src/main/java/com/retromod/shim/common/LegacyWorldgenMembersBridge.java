/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/** Sends old calls and constants of the chunk, biome, noise, spawn and villager classes to their rebuilt forms. */
public final class LegacyWorldgenMembersBridge {

    static final String MEMBERS = RebuiltApiClasses.ROOT + "minecraft/world/level/levelgen/LegacyWorldgenMembers";
    // The members only 26.3 links, kept apart so an older host never embeds calls it lacks.
    static final String MEMBERS_263 = MEMBERS + "263";

    static final String CHUNK = "net/minecraft/world/level/chunk/ChunkAccess";
    static final String BLOCK_POS = "Lnet/minecraft/core/BlockPos;";
    static final String BLOCK_STATE = "Lnet/minecraft/world/level/block/state/BlockState;";
    static final String SET_BLOCK_OLD = "(" + BLOCK_POS + BLOCK_STATE + "Z)" + BLOCK_STATE;
    static final String SET_BLOCK_NEW = "(" + BLOCK_POS + BLOCK_STATE + "I)" + BLOCK_STATE;
    static final String SPAWNER_DATA = "net/minecraft/world/level/biome/MobSpawnSettings$SpawnerData";
    static final String VILLAGER_TYPE = "net/minecraft/world/entity/npc/villager/VillagerType";
    static final String RESOURCE_KEY = "Lnet/minecraft/resources/ResourceKey;";
    static final String CODEC = "Lcom/mojang/serialization/Codec;";
    static final String MAP_CODEC = "Lcom/mojang/serialization/MapCodec;";
    static final String RANDOM_STATE = "net/minecraft/world/level/levelgen/RandomState";
    static final String SAMPLER = "Lnet/minecraft/world/level/biome/Climate$Sampler;";
    static final String BIOME_SOURCE = "net/minecraft/world/level/biome/BiomeSource";
    static final String NOISE_BIOME_OLD = "(III" + SAMPLER + ")Lnet/minecraft/core/Holder;";
    static final String PAIR = "Lcom/mojang/datafixers/util/Pair;";
    static final String SEARCH = "Ljava/util/function/Predicate;Lnet/minecraft/util/RandomSource;";
    static final String FIND_SHORT_OLD = "(IIII" + SEARCH + SAMPLER + ")" + PAIR;
    static final String FIND_LONG_OLD = "(IIIII" + SEARCH + "Z" + SAMPLER + ")" + PAIR;
    static final String CREATE_OLD = "(Lnet/minecraft/world/level/levelgen/NoiseGeneratorSettings;Lnet/minecraft/core/HolderGetter;J)L"
            + "net/minecraft/world/level/levelgen/RandomState;";
    static final String CREATE_NEW = "(Lnet/minecraft/core/HolderGetter;JLnet/minecraft/world/level/levelgen/NoiseGeneratorSettings;)L"
            + "net/minecraft/world/level/levelgen/RandomState;";
    static final String RANDOM_FACTORY = "Lnet/minecraft/world/level/levelgen/PositionalRandomFactory;";
    static final String LEGACY_BIOME_SOURCE = RebuiltApiClasses.ROOT + "minecraft/world/level/biome/LegacyBiomeSource";
    /** The base the codec bridge moves biome sources onto, generated in {@link LegacyCodecTypeBridge}. */
    static final String CODEC_BIOME_SOURCE = "com/retromod/generated/LegacyBiomeSource";
    static final String CONFIGURED_FEATURE = "net/minecraft/world/level/levelgen/feature/ConfiguredFeature";
    static final String FEATURE = "net/minecraft/world/level/levelgen/feature/Feature";

    // Vanilla classes a mod calls these members on; a mod's own subclass keeps its own methods.
    private static final String[] CHUNKS = {CHUNK, "net/minecraft/world/level/chunk/LevelChunk",
            "net/minecraft/world/level/chunk/ProtoChunk", "net/minecraft/world/level/chunk/ImposterProtoChunk"};
    private static final String[] BIOME_SOURCES = {BIOME_SOURCE, "net/minecraft/world/level/biome/MultiNoiseBiomeSource",
            "net/minecraft/world/level/biome/FixedBiomeSource", "net/minecraft/world/level/biome/CheckerboardColumnBiomeSource",
            "net/minecraft/world/level/biome/TheEndBiomeSource"};

    private LegacyWorldgenMembersBridge() {}

    /** The members 1.21.5 to 26.2 reshaped; registered from the 26.1 to 26.2 moves, for each one the host changed. */
    public static void registerOlder(RetromodTransformer t) {
        ClassNode chunk = ClassResourceInspector.read(CHUNK);
        ClassNode spawner = ClassResourceInspector.read(SPAWNER_DATA);
        ClassNode villager = ClassResourceInspector.read(VILLAGER_TYPE);
        boolean chunkFlags = chunk == null || (!hasMethod(chunk, "setBlockState", SET_BLOCK_OLD)
                && hasMethod(chunk, "setBlockState", SET_BLOCK_NEW));
        boolean spawnerMapCodec = spawner == null || fieldIs(spawner, "CODEC", MAP_CODEC);
        boolean villagerKeys = villager == null || fieldIs(villager, "PLAINS", RESOURCE_KEY);
        registerOlder(t, chunkFlags, spawnerMapCodec, villagerKeys);
    }

    /** Unconditional registration for transform-shape tests. */
    static void registerOlder(RetromodTransformer t, boolean chunkFlags, boolean spawnerMapCodec, boolean villagerKeys) {
        if (!chunkFlags && !spawnerMapCodec && !villagerKeys) return;
        RebuiltApiClasses.registerTree(t, MEMBERS);
        // A chunk's moved-by-piston boolean became one bit of the update flags.
        if (chunkFlags) {
            for (String owner : CHUNKS) {
                t.registerMethodRedirect(owner, "setBlockState", SET_BLOCK_OLD,
                        MEMBERS, "setBlockState", "(L" + CHUNK + ";" + BLOCK_POS + BLOCK_STATE + "Z)" + BLOCK_STATE, true);
            }
        }
        // The spawn entry's codec became a map codec; an old read takes the codec it wraps.
        if (spawnerMapCodec) {
            t.registerStaticFieldTypeDrift(SPAWNER_DATA, CODEC, MAP_CODEC,
                    MEMBERS, "codecOf", "(" + MAP_CODEC + ")" + CODEC);
        }
        // The villager type constants became registry keys; an old read takes the registered type.
        if (villagerKeys) {
            t.registerStaticFieldTypeDrift(VILLAGER_TYPE, "L" + VILLAGER_TYPE + ";", RESOURCE_KEY,
                    MEMBERS, "villagerType", "(" + RESOURCE_KEY + ")L" + VILLAGER_TYPE + ";");
        }
    }

    /** The members 26.3 reshaped; registered from the 26.2 to 26.3 moves, when the host lost the old ones. */
    public static void register263(RetromodTransformer t) {
        ClassNode randomState = ClassResourceInspector.read(RANDOM_STATE);
        ClassNode source = ClassResourceInspector.read(BIOME_SOURCE);
        boolean samplerGone = randomState == null || !hasMethod(randomState, "sampler", "()" + SAMPLER);
        boolean noiseBiomeGone = source == null || !hasMethod(source, "getNoiseBiome", NOISE_BIOME_OLD);
        boolean configuredGone = ClassResourceInspector.read(CONFIGURED_FEATURE) == null
                && LegacyFeatureBridge.hostHasFeatureInterface();
        register263(t, samplerGone, noiseBiomeGone, configuredGone);
        boolean findGone = source == null || !hasMethod(source, "findBiomeHorizontal", FIND_LONG_OLD);
        boolean namedRandomsGone = randomState == null || !hasMethod(randomState, "oreRandom", "()" + RANDOM_FACTORY);
        registerSearches263(t, findGone, namedRandomsGone);
        // 26.4 renamed the reordered create to createForTesting, which the 26.4 shim points the rebuilt call at.
        boolean createReordered = randomState == null || (!hasMethod(randomState, "create", CREATE_OLD)
                && (hasMethod(randomState, "create", CREATE_NEW) || hasMethod(randomState, "createForTesting", CREATE_NEW)));
        if (createReordered) registerCreate263(t);
    }

    /** RandomState.create(settings, noises, seed), which 26.3 takes as (noises, seed, settings). */
    static void registerCreate263(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, MEMBERS_263);
        t.registerMethodRedirect(RANDOM_STATE, "create", CREATE_OLD, MEMBERS_263, "createRandomState", CREATE_OLD);
    }

    /** The biome search that took a sampler, and the ore and aquifer randoms, which 26.3 makes on request by name. */
    static void registerSearches263(RetromodTransformer t, boolean findGone, boolean namedRandomsGone) {
        if (findGone || namedRandomsGone) RebuiltApiClasses.registerTree(t, MEMBERS_263);
        if (findGone) {
            for (String owner : BIOME_SOURCES) {
                t.registerMethodRedirect(owner, "findBiomeHorizontal", FIND_SHORT_OLD, MEMBERS_263, "findBiomeHorizontal",
                        "(L" + BIOME_SOURCE + ";" + FIND_SHORT_OLD.substring(1), true);
                t.registerMethodRedirect(owner, "findBiomeHorizontal", FIND_LONG_OLD, MEMBERS_263, "findBiomeHorizontal",
                        "(L" + BIOME_SOURCE + ";" + FIND_LONG_OLD.substring(1), true);
            }
        }
        if (namedRandomsGone) {
            for (String name : new String[]{"oreRandom", "aquiferRandom"}) {
                t.registerMethodRedirect(RANDOM_STATE, name, "()" + RANDOM_FACTORY,
                        MEMBERS_263, name, "(L" + RANDOM_STATE + ";)" + RANDOM_FACTORY, true);
            }
        }
    }

    /** Unconditional registration for transform-shape tests. */
    static void register263(RetromodTransformer t, boolean samplerGone, boolean noiseBiomeGone, boolean configuredGone) {
        if (samplerGone || noiseBiomeGone) RebuiltApiClasses.registerTree(t, MEMBERS_263);
        // The climate sampler is now built for a sampling context.
        if (samplerGone) {
            t.registerMethodRedirect(RANDOM_STATE, "sampler", "()" + SAMPLER,
                    MEMBERS_263, "sampler", "(L" + RANDOM_STATE + ";)" + SAMPLER, true);
        }
        // A biome lookup now goes through the resolver a source builds for a sampler. Only vanilla sources are
        // redirected, because a mod's own source still declares the old method.
        if (noiseBiomeGone) {
            for (String owner : BIOME_SOURCES) {
                t.registerMethodRedirect(owner, "getNoiseBiome", NOISE_BIOME_OLD,
                        MEMBERS_263, "getNoiseBiome", "(L" + BIOME_SOURCE + ";III" + SAMPLER + ")Lnet/minecraft/core/Holder;",
                        true);
            }
        }
        // A mod's own source moves onto a rebuilt base that answers the resolver from its old lookup. Where the codec
        // bridge already moves sources onto its generated base, that base sits on the rebuilt one instead.
        if (noiseBiomeGone) {
            RebuiltApiClasses.registerTree(t, LEGACY_BIOME_SOURCE);
            if (!t.getSyntheticClasses().containsKey(CODEC_BIOME_SOURCE)) t.registerSuperclassRebase(BIOME_SOURCE, LEGACY_BIOME_SOURCE);
        }
        // A configured feature is the 26.3 feature itself, with the same place method.
        if (configuredGone) {
            t.registerClassRedirect(CONFIGURED_FEATURE, FEATURE);
            t.limitClassRedirectToModsBefore(CONFIGURED_FEATURE, "26.3");
            registerFeatureType(t);
        }
    }

    /** {@code configuredFeature.feature()}: the feature's type, which 26.3 keeps as the codec FEATURE_TYPE registers. */
    static void registerFeatureType(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, LegacyFeatureBridge.HELPERS);
        String type = "(L" + FEATURE + ";)Lcom/mojang/serialization/MapCodec;";
        // The class move may run before or after this, so both owners are keyed. A codec is no Feature, so the
        // result is not cast back; old callers hand it on to a registry lookup that takes any object.
        for (String owner : new String[] {CONFIGURED_FEATURE, FEATURE}) {
            t.registerUncastReturnRedirect(owner, "feature", "()L" + FEATURE + ";", LegacyFeatureBridge.HELPERS, "featureType", type);
        }
    }

    /** Whether the host's biome source dropped the old lookup, as 26.3's did; offline, the target version decides. */
    static boolean hostDropsNoiseBiome() {
        ClassNode source = ClassResourceInspector.read(BIOME_SOURCE);
        if (source == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.3") >= 0;
        return !hasMethod(source, "getNoiseBiome", NOISE_BIOME_OLD);
    }

    private static boolean hasMethod(ClassNode owner, String name, String desc) {
        for (MethodNode method : owner.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) return true;
        }
        return false;
    }

    private static boolean fieldIs(ClassNode owner, String name, String desc) {
        for (FieldNode field : owner.fields) {
            if (field.name.equals(name)) return field.desc.equals(desc);
        }
        return false;
    }
}
