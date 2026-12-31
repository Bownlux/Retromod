/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;

import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.POP;

/** The 26.4 changes to world content, entities and commands that mods built for 26.3 and earlier still call. */
public final class LegacyWorldContent264 {

    static final String FLUIDS = RebuiltApiClasses.ROOT + "minecraft/world/level/material/LegacyFluids264";
    static final String BIOMES = RebuiltApiClasses.ROOT + "minecraft/world/level/biome/LegacyLevelBiomes264";
    static final String LEVEL_CALLS = RebuiltApiClasses.ROOT + "minecraft/world/level/LegacyLevelCalls264";
    static final String DYE_COLORS = RebuiltApiClasses.ROOT + "minecraft/world/item/LegacyDyeColors";

    static final String FLUID = "net/minecraft/world/level/material/Fluid";
    static final String FLOWING_FLUID = "net/minecraft/world/level/material/FlowingFluid";
    static final String FLUID_STATE = "net/minecraft/world/level/material/FluidState";
    static final String HOLDER = "Lnet/minecraft/core/Holder;";
    static final String BIOME_MANAGER = "net/minecraft/world/level/biome/BiomeManager";
    static final String LEVEL_READER = "net/minecraft/world/level/LevelReader";
    static final String CHUNK_ACCESS = "net/minecraft/world/level/chunk/ChunkAccess";
    static final String LEVEL = "net/minecraft/world/level/Level";
    static final String STRUCTURE_START = "net/minecraft/world/level/levelgen/structure/StructureStart";
    static final String GENERATION_CONTEXT = "net/minecraft/world/level/levelgen/WorldGenerationContext";
    static final String ANCHOR_CONTEXT = "net/minecraft/world/level/levelgen/VerticalAnchor$Context";
    static final String POOLS = "net/minecraft/world/level/levelgen/structure/pools/";
    static final String PROJECTION = "L" + POOLS + "StructureTemplatePool$Projection;";

    // Every level type an old call can name for the quart-based biome reads 26.4 removed, all of them level readers.
    static final String[] LEVEL_OWNERS = {
        LEVEL_READER, "net/minecraft/world/level/LevelAccessor", "net/minecraft/world/level/WorldGenLevel",
        "net/minecraft/world/level/ServerLevelAccessor", LEVEL, "net/minecraft/server/level/ServerLevel",
        "net/minecraft/client/multiplayer/ClientLevel", "net/minecraft/server/level/WorldGenRegion",
    };
    static final String[] CHUNK_OWNERS = {
        CHUNK_ACCESS, "net/minecraft/world/level/chunk/LevelChunk", "net/minecraft/world/level/chunk/ProtoChunk",
        "net/minecraft/world/level/chunk/ImposterProtoChunk",
    };

    // The pool element constructors 26.4 gave a trailing optional corner constraint; an old element has none.
    static final String[][] POOL_ELEMENTS = {
        {"StructurePoolElement", "(" + PROJECTION + ")V"},
        {"ListPoolElement", "(Ljava/util/List;" + PROJECTION + ")V"},
        {"FeaturePoolElement", "(" + HOLDER + PROJECTION + ")V"},
        {"SinglePoolElement", "(Lcom/mojang/datafixers/util/Either;" + HOLDER + PROJECTION + "Ljava/util/Optional;)V"},
        {"LegacySinglePoolElement", "(Lcom/mojang/datafixers/util/Either;" + HOLDER + PROJECTION + "Ljava/util/Optional;)V"},
    };

    private LegacyWorldContent264() {}

    /** Registers every repair; the 26.4 shim calls this inside its host-code window. */
    public static void register(RetromodTransformer t) {
        registerFluids(t);
        registerBiomes(t);
        registerLevelReads(t);
        registerStructures(t);
        registerGenerationContext(t);
        registerCrashReports(t);
        registerDyeColorFields(t);
        LegacyDispensers264.register(t);
        LegacyLookControl264.register(t);
        LegacyLeavesSounds264.register(t);
        LegacyCommandCalls264.register(t);
        LegacyContentMembers264.register(t);
        LegacyGameMembers264.register(t);
        LegacyWorldgenMembers264.register(t);
        LegacyWorldCommands264.register(t);
    }

    // A fluid's source and flowing forms became one fluid with a source property.
    private static void registerFluids(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, FLUIDS);
        String flowing = "L" + FLOWING_FLUID + ";";
        String fluid = "L" + FLUID + ";";
        String tag = "Lnet/minecraft/tags/TagKey;";
        // A mod fluid that inherits these names its own class, so each is found through the hierarchy too.
        t.registerInheritedMethodRedirect(FLOWING_FLUID, "getSource", "(Z)L" + FLUID_STATE + ";",
                FLUIDS, "getSource", "(" + flowing + "Z)L" + FLUID_STATE + ";");
        t.registerInheritedMethodRedirect(FLOWING_FLUID, "getSource", "()" + fluid, FLUIDS, "getSource", "(" + flowing + ")" + fluid);
        t.registerInheritedMethodRedirect(FLOWING_FLUID, "getFlowing", "()" + fluid, FLUIDS, "getFlowing", "(" + flowing + ")" + fluid);
        t.registerInheritedMethodRedirect(FLUID, "is", "(" + tag + ")Z", FLUIDS, "is", "(" + fluid + tag + ")Z");
        for (String owner : new String[] {FLOWING_FLUID, "net/minecraft/world/level/material/WaterFluid",
                "net/minecraft/world/level/material/LavaFluid"}) {
            t.registerMethodRedirect(owner, "getSource", "(Z)L" + FLUID_STATE + ";",
                    FLUIDS, "getSource", "(" + flowing + "Z)L" + FLUID_STATE + ";", true);
            t.registerMethodRedirect(owner, "getSource", "()" + fluid, FLUIDS, "getSource", "(" + flowing + ")" + fluid, true);
            t.registerMethodRedirect(owner, "getFlowing", "()" + fluid, FLUIDS, "getFlowing", "(" + flowing + ")" + fluid, true);
            t.registerMethodRedirect(owner, "is", "(" + tag + ")Z", FLUIDS, "is", "(" + fluid + tag + ")Z", true);
        }
        t.registerMethodRedirect(FLUID, "is", "(" + tag + ")Z", FLUIDS, "is", "(" + fluid + tag + ")Z", true);
        LegacyModFluids264.register(t);
    }

    // Biomes are stored per block on 26.4, and levels lost their biome manager.
    private static void registerBiomes(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, BIOMES);
        String reader = "L" + LEVEL_READER + ";";
        String manager = "L" + BIOME_MANAGER + ";";
        for (String owner : LEVEL_OWNERS) {
            t.registerMethodRedirect(owner, "getBiomeManager", "()" + manager, BIOMES, "getBiomeManager",
                    "(" + reader + ")" + manager, true);
            t.registerMethodRedirect(owner, "getNoiseBiome", "(III)" + HOLDER, BIOMES, "getNoiseBiome",
                    "(" + reader + "III)" + HOLDER, true);
            t.registerMethodRedirect(owner, "getUncachedNoiseBiome", "(III)" + HOLDER, BIOMES, "getUncachedNoiseBiome",
                    "(" + reader + "III)" + HOLDER, true);
        }
        // A mod level, such as a fake level for rendering, names its own class.
        t.registerInheritedMethodRedirect(LEVEL, "getBiomeManager", "()" + manager, BIOMES, "getBiomeManager",
                "(" + reader + ")" + manager);
        t.registerInheritedMethodRedirect(LEVEL, "getNoiseBiome", "(III)" + HOLDER, BIOMES, "getNoiseBiome",
                "(" + reader + "III)" + HOLDER);
        String chunk = "L" + CHUNK_ACCESS + ";";
        for (String owner : CHUNK_OWNERS) {
            t.registerMethodRedirect(owner, "getNoiseBiome", "(III)" + HOLDER, BIOMES, "getNoiseBiome",
                    "(" + chunk + "III)" + HOLDER, true);
        }
        String section = "Lnet/minecraft/world/level/chunk/LevelChunkSection;";
        t.registerMethodRedirect("net/minecraft/world/level/chunk/LevelChunkSection", "getNoiseBiome", "(III)" + HOLDER,
                BIOMES, "getNoiseBiome", "(" + section + "III)" + HOLDER, true);
        // The manager's quart read took the name of the resolver it implements.
        t.registerMethodRedirect(BIOME_MANAGER, "getNoiseBiomeAtQuart", "(III)" + HOLDER, BIOMES, "getNoiseBiomeAtQuart",
                "(" + manager + "III)" + HOLDER, true);
        t.registerMethodRedirect(BIOME_MANAGER, "getNoiseBiomeAtPosition", "(Lnet/minecraft/core/BlockPos;)" + HOLDER,
                BIOMES, "getNoiseBiomeAtPosition", "(" + manager + "Lnet/minecraft/core/BlockPos;)" + HOLDER, true);
        t.registerMethodRedirect(BIOME_MANAGER, "getNoiseBiomeAtPosition", "(DDD)" + HOLDER, BIOMES, "getNoiseBiomeAtPosition",
                "(" + manager + "DDD)" + HOLDER, true);
    }

    // The level debug flag, the player's hurt check and the entity water flag, answered from what 26.4 keeps.
    private static void registerLevelReads(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, LEVEL_CALLS);
        String level = "L" + LEVEL + ";";
        for (String owner : new String[] {LEVEL, "net/minecraft/server/level/ServerLevel", "net/minecraft/client/multiplayer/ClientLevel"}) {
            t.registerMethodRedirect(owner, "isDebug", "()Z", LEVEL_CALLS, "isDebug", "(" + level + ")Z", true);
        }
        t.registerInheritedMethodRedirect(LEVEL, "isDebug", "()Z", LEVEL_CALLS, "isDebug", "(" + level + ")Z");
        String player = "net/minecraft/world/entity/player/Player";
        for (String owner : new String[] {player, "net/minecraft/server/level/ServerPlayer",
                "net/minecraft/client/player/LocalPlayer", "net/minecraft/client/player/AbstractClientPlayer"}) {
            t.registerMethodRedirect(owner, "isHurt", "()Z", LEVEL_CALLS, "isHurt", "(L" + player + ";)Z", true);
        }
        t.registerInheritedMethodRedirect(player, "isHurt", "()Z", LEVEL_CALLS, "isHurt", "(L" + player + ";)Z");
        // A write to the old flag has nothing on 26.4 to change, so it is dropped.
        String entity = "net/minecraft/world/entity/Entity";
        t.registerTypedFieldStaticBridge(entity, "wasTouchingWater", "Z", LEVEL_CALLS, "wasTouchingWater",
                "(L" + entity + ";)Z", "setWasTouchingWater", "(L" + entity + ";Z)V");
    }

    private static void registerStructures(RetromodTransformer t) {
        String start = "L" + STRUCTURE_START + ";";
        // 26.4 answers a missing structure with null instead of an empty start, so both old reads handle null.
        t.registerMethodRedirect(STRUCTURE_START, "isValid", "()Z", LEVEL_CALLS, "isValid", "(" + start + ")Z", true);
        t.registerStaticFieldBridge(STRUCTURE_START, "INVALID_START", LEVEL_CALLS, "invalidStart", "()" + start, null, null);
        for (String[] element : POOL_ELEMENTS) {
            String owner = POOLS + element[0];
            t.registerSuperConstructorAdapter(owner, element[1], element[1].replace(")V", "Ljava/util/Optional;)V"),
                    mv -> mv.visitMethodInsn(INVOKESTATIC, "java/util/Optional", "empty", "()Ljava/util/Optional;", false));
        }
        // An imposter chunk no longer takes whether it may be written to.
        String chunk = "net/minecraft/world/level/chunk/ImposterProtoChunk";
        String levelChunk = "Lnet/minecraft/world/level/chunk/LevelChunk;";
        t.registerSuperConstructorAdapter(chunk, "(" + levelChunk + "Z)V", "(" + levelChunk + ")V", mv -> mv.visitInsn(POP));
        // The generator's own height became getFirstFreeHeight, which 26.3 answered with it.
        String generator = "net/minecraft/world/level/chunk/ChunkGenerator";
        String height = "(IILnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/world/level/LevelHeightAccessor;"
                + "Lnet/minecraft/world/level/levelgen/RandomState;)I";
        t.registerInheritedMethodRedirect(generator, "getBaseHeight", height, generator, "getFirstFreeHeight", height);
        t.registerMethodRedirect(generator, "getBaseHeight", height, generator, "getFirstFreeHeight", height);
    }

    // WorldGenerationContext became VerticalAnchor.Context with the same three values.
    private static void registerGenerationContext(RetromodTransformer t) {
        t.registerClassRedirect(GENERATION_CONTEXT, ANCHOR_CONTEXT);
        // A placement context handed on as the old generation context hands on its anchor context.
        LegacyRetypedValues264.register(t);
        // VerticalAnchor became a record, so its calls are virtual.
        String anchor = "net/minecraft/world/level/levelgen/VerticalAnchor";
        t.registerClassOwner(anchor);
        // Its BOTTOM and TOP constants went private; bottom() and top() return the same instances.
        t.registerStaticFieldBridge(anchor, "BOTTOM", anchor, "bottom", "()L" + anchor + ";", null, null);
        t.registerStaticFieldBridge(anchor, "TOP", anchor, "top", "()L" + anchor + ";", null, null);
        String heightProvider = "net/minecraft/world/level/levelgen/heightproviders/HeightProvider";
        String sample = "(Lnet/minecraft/util/RandomSource;L%C;)I";
        String generator = "Lnet/minecraft/world/level/chunk/ChunkGenerator;";
        String heightAccessor = "Lnet/minecraft/world/level/LevelHeightAccessor;";
        String accessor = "Lnet/minecraft/world/level/LevelAccessor;";
        String context = "L" + ANCHOR_CONTEXT + ";";
        // A call compiled against 26.3 names the old class until the class move rewrites it, so both spellings register.
        for (String owner : new String[] {GENERATION_CONTEXT, ANCHOR_CONTEXT}) {
            String old = "L" + owner + ";";
            t.registerMethodRedirect(owner, "getMinGenY", "()I", ANCHOR_CONTEXT, "minY", "()I");
            t.registerMethodRedirect(owner, "getGenDepth", "()I", ANCHOR_CONTEXT, "height", "()I");
            t.registerMethodRedirect(owner, "of", "(" + accessor + ")" + old, ANCHOR_CONTEXT, "from", "(" + accessor + ")" + context);
            t.registerConstructorRedirect(owner, "(" + generator + heightAccessor + ")V", ANCHOR_CONTEXT, "from",
                    "(" + generator + heightAccessor + ")" + context);
            t.registerMethodRedirect(anchor, "resolveY", "(" + old + ")I", anchor, "resolveY", "(" + context + ")I");
            t.registerMethodRedirect(heightProvider, "sample", sample.replace("%C", owner), heightProvider, "sample",
                    sample.replace("%C", ANCHOR_CONTEXT));
        }
    }

    // The crash report helpers for levels and blocks moved, unchanged, to CrashReportUtil.
    private static void registerCrashReports(RetromodTransformer t) {
        String category = "net/minecraft/CrashReportCategory";
        String util = "net/minecraft/CrashReportUtil";
        String height = "Lnet/minecraft/world/level/LevelHeightAccessor;";
        String pos = "Lnet/minecraft/core/BlockPos;";
        String[][] moved = {
            {"formatLocation", "(" + height + "DDD)Ljava/lang/String;"},
            {"formatLocation", "(" + height + pos + ")Ljava/lang/String;"},
            {"formatLocation", "(" + height + "III)Ljava/lang/String;"},
            {"populateBlockDetails", "(L" + category + ";" + height + pos + "Lnet/minecraft/world/level/block/state/BlockState;)V"},
            {"populateBlockLocationDetails", "(L" + category + ";" + height + pos + ")L" + category + ";"},
        };
        for (String[] method : moved) {
            t.registerMethodRedirect(category, method[0], method[1], util, method[0], method[1]);
            // An old mixin hook on one follows it into a new mixin on CrashReportUtil.
            com.retromod.mixin.MixinRelocations.registerStaticMove(t, category, method[0], method[1], util);
        }
    }

    // Reads of a dye's old color fields go to the color tables 26.4 keeps, as its getters already do.
    private static void registerDyeColorFields(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, DYE_COLORS);
        String dye = "net/minecraft/world/item/DyeColor";
        for (String field : new String[] {"textureDiffuseColor", "fireworkColor", "textColor"}) {
            t.registerTypedFieldStaticBridge(dye, field, "I", DYE_COLORS, field, "(L" + dye + ";)I", null, null);
        }
    }
}
