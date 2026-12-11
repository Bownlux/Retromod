/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.util.HostLibraryNames;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

import static org.objectweb.asm.Opcodes.*;

/** 26.4's removed or reshaped game members with a direct answer: text, debug flags, parsing, blocks, items and pathing. */
public final class LegacyGameMembers264 {

    static final String ID_MAPPERS = RebuiltApiClasses.ROOT + "minecraft/network/codec/LegacyIdMappers264";
    static final String TYPED_DATA = RebuiltApiClasses.ROOT + "minecraft/util/LegacyTypedData264";
    static final String HELPER = "com/retromod/generated/LegacyGameMembers264";
    static final String FLAT = RebuiltApiClasses.ROOT + "minecraft/network/chat/LegacyFlatComponents264";
    static final String REGISTRY_OPS = RebuiltApiClasses.ROOT + "minecraft/resources/LegacyRegistryOps264";
    private static final String UTIL = "net/minecraft/util/Util";
    private static final String COLLECTOR = "net/minecraft/util/ProblemReporter$Collector";
    private static final String TAG_PARSER = "net/minecraft/nbt/TagParser";
    private static final String READER = "Lcom/mojang/brigadier/StringReader;";
    private static final String PARSER_STATE = "net/minecraft/util/parsing/packrat/commands/CommandParserState";
    private static final String STONECUTTER = "net/minecraft/world/inventory/StonecutterMenu";
    private static final String SHEARS = "net/minecraft/world/item/ShearsItem";
    private static final String TOOL = "Lnet/minecraft/world/item/component/Tool;";
    private static final String BLOCK = "net/minecraft/world/level/block/Block";
    private static final String DROPS_ARGS = "Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;"
            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/BlockEntity;";
    private static final String SPAWN_INFO = "net/minecraft/network/protocol/game/CommonPlayerSpawnInfo";
    // CommonPlayerSpawnInfo's constructor around the seed and debug flag 26.4 dropped.
    private static final String SPAWN_HEAD = "Lnet/minecraft/core/Holder;Lnet/minecraft/resources/ResourceKey;";
    private static final String SPAWN_TAIL = "Ljava/util/Optional;II";
    private static final String SPAWN_OLD = "(" + SPAWN_HEAD + "JLnet/minecraft/world/level/GameType;Ljava/util/Optional;ZZ" + SPAWN_TAIL + ")";
    private static final String SPAWN_NEW = "(" + SPAWN_HEAD + "Lnet/minecraft/world/level/GameType;Ljava/util/Optional;Z" + SPAWN_TAIL + ")";

    // Structure.generate between the template manager and the height accessor: 26.4 dropped the reference count there.
    private static final String STRUCTURE = "net/minecraft/world/level/levelgen/structure/Structure";
    private static final String START = "net/minecraft/world/level/levelgen/structure/StructureStart";
    private static final String GENERATE_HEAD = "Lnet/minecraft/core/Holder;Lnet/minecraft/resources/ResourceKey;%P"
            + "Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/world/level/biome/BiomeSource;"
            + "Lnet/minecraft/world/level/biome/Climate$Sampler;Lnet/minecraft/world/level/levelgen/RandomState;"
            + "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplateManager;JLnet/minecraft/world/level/ChunkPos;";
    private static final String GENERATE_TAIL = "Lnet/minecraft/world/level/LevelHeightAccessor;Ljava/util/function/Predicate;)L" + START + ";";
    static final String OLD_GENERATE = "(" + GENERATE_HEAD.replace("%P", "Lnet/minecraft/core/RegistryAccess;") + "I" + GENERATE_TAIL;
    static final String NEW_GENERATE = "(" + GENERATE_HEAD.replace("%P", "Lnet/minecraft/core/HolderGetter$Provider;") + GENERATE_TAIL;

    // PathType constants 26.4 renamed with the same malus and role, read from the 26.3 and 26.4 jars.
    static final String[][] PATH_TYPES = {
        {"COCOA", "AVOID_IN_AIR"}, {"STICKY_HONEY", "STICKY"}, {"TRAPDOOR", "DROP_DOWN"}, {"ON_TOP_OF_TRAPDOOR", "ON_TOP_OF_DROP_DOWN"},
    };

    private LegacyGameMembers264() {}

    /** Registers the repairs; the 26.4 shim calls this, so 26.3 and older hosts keep their members. */
    public static void register(RetromodTransformer t) {
        t.registerSyntheticClass(HELPER, generateHelper());
        registerText(t);
        registerDevelopmentHooks(t);
        // ByteBufCodecs lost its IdMap form; the rebuilt one passes the map's two lookups.
        RebuiltApiClasses.registerTree(t, ID_MAPPERS);
        String idMapper = "(Lnet/minecraft/core/IdMap;)Lnet/minecraft/network/codec/StreamCodec;";
        t.registerMethodRedirect("net/minecraft/network/codec/ByteBufCodecs", "idMapper", idMapper, ID_MAPPERS, "idMapper", idMapper);
        // Util's typed data round trips are gone; the rebuilt ones read through DataFixerUpper the same way.
        RebuiltApiClasses.registerTree(t, TYPED_DATA);
        String typed = "Lcom/mojang/datafixers/Typed;";
        String dataType = "Lcom/mojang/datafixers/types/Type;";
        String dynamic = "Lcom/mojang/serialization/Dynamic;";
        String[][] typedCalls = {
            {"writeAndReadTypedOrThrow", "(" + typed + dataType + "Ljava/util/function/UnaryOperator;)" + typed},
            {"readTypedOrThrow", "(" + dataType + dynamic + ")" + typed},
            {"readTypedOrThrow", "(" + dataType + dynamic + "Z)" + typed},
        };
        for (String[] call : typedCalls) {
            t.registerMethodRedirect("net/minecraft/util/Util", call[0], call[1], TYPED_DATA, call[0], call[1]);
        }
        // A collector is empty when it has no problems; tag parsing reads through a parser state now.
        t.registerMethodRedirect(COLLECTOR, "isEmpty", "()Z", HELPER, "isEmpty", "(L" + COLLECTOR + ";)Z", true);
        t.registerMethodRedirect(TAG_PARSER, "parseFully", "(" + READER + ")Ljava/lang/Object;", HELPER, "parseFully",
                "(L" + TAG_PARSER + ";" + READER + ")Ljava/lang/Object;", true);
        t.registerMethodRedirect("net/minecraft/world/level/levelgen/RandomState", "surfaceSystem",
                "()Lnet/minecraft/world/level/levelgen/material/MaterialSystem;", "net/minecraft/world/level/levelgen/RandomState",
                "materialSystem", "()Lnet/minecraft/world/level/levelgen/material/MaterialSystem;");
        registerItemsAndBlocks(t);
        registerSpawnInfo(t);
        registerRegistryOps(t);
        // The start a structure generates takes the old reference count afterwards.
        t.registerMethodRedirect(STRUCTURE, "generate", OLD_GENERATE, HELPER, "generateStructure", "(L" + STRUCTURE + ";" + OLD_GENERATE.substring(1), true);
        for (String[] type : PATH_TYPES) {
            t.registerFieldRedirect("net/minecraft/world/level/pathfinder/PathType", type[0],
                    "net/minecraft/world/level/pathfinder/PathType", type[1]);
        }
    }

    private static void registerText(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, FLAT);
        String component = "Lnet/minecraft/network/chat/Component;";
        String style = "Lnet/minecraft/network/chat/Style;";
        for (String owner : new String[] {"net/minecraft/network/chat/Component", "net/minecraft/network/chat/MutableComponent"}) {
            t.registerMethodRedirect(owner, "toFlatList", "()Ljava/util/List;", FLAT, "toFlatList", "(" + component + ")Ljava/util/List;", true);
            t.registerMethodRedirect(owner, "toFlatList", "(" + style + ")Ljava/util/List;", FLAT, "toFlatList",
                    "(" + component + style + ")Ljava/util/List;", true);
        }
    }

    // 26.4 dropped the in-IDE switch: the game never runs in an IDE for an old mod's checks, and a pause only logs.
    private static void registerDevelopmentHooks(RetromodTransformer t) {
        t.registerStandInStaticFieldBridge("net/minecraft/SharedConstants", "IS_RUNNING_IN_IDE", HELPER, "isRunningInIde", "()Z");
        t.registerMethodRedirect(UTIL, "pauseInIde", "(Ljava/lang/Throwable;)Ljava/lang/Throwable;", HELPER, "pauseInIde",
                "(Ljava/lang/Throwable;)Ljava/lang/Throwable;");
        t.registerMethodRedirect(UTIL, "logAndPauseIfInIde", "(Ljava/lang/String;)V", HELPER, "logAndPauseIfInIde", "(Ljava/lang/String;)V");
        t.registerMethodRedirect(UTIL, "logAndPauseIfInIde", "(Ljava/lang/String;Ljava/lang/Throwable;)V", HELPER, "logAndPauseIfInIde",
                "(Ljava/lang/String;Ljava/lang/Throwable;)V");
    }

    private static void registerItemsAndBlocks(RetromodTransformer t) {
        // Shears tools name blocks through registries now; a mod's item is built while only the built-in ones exist.
        t.registerMethodRedirect(SHEARS, "createToolProperties", "()" + TOOL, HELPER, "createShearsTool", "()" + TOOL);
        t.registerMethodRedirect(STONECUTTER, "getNumberOfVisibleRecipes", "()I", HELPER, "getNumberOfVisibleRecipes",
                "(L" + STONECUTTER + ";)I", true);
        // The drops of a block broken by nothing, with no tool, as 26.3's four-argument form gave them.
        t.registerMethodRedirect(BLOCK, "getDrops", "(" + DROPS_ARGS + ")Ljava/util/List;", HELPER, "getDrops",
                "(" + DROPS_ARGS + ")Ljava/util/List;");
    }

    // RegistryOps' info lookup became HolderGetter.Provider, whose lookup has the same erasure, and a provider is kept as it is.
    private static void registerRegistryOps(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, REGISTRY_OPS);
        String ops = "net/minecraft/resources/RegistryOps";
        String infoLookup = ops + "$RegistryInfoLookup";
        String adapter = ops + "$HolderLookupAdapter";
        String getterProvider = "net/minecraft/core/HolderGetter$Provider";
        String lookupProvider = "net/minecraft/core/HolderLookup$Provider";
        String lookup = "L" + lookupProvider + ";";
        t.registerClassRedirect(infoLookup, getterProvider);
        t.registerClassRedirect(adapter, lookupProvider);
        t.registerConstructorRedirect(adapter, "(" + lookup + ")V", REGISTRY_OPS, "adapter", "(" + lookup + ")" + lookup);
        // Each field read is registered as written and as the class moves above rewrite it.
        for (String desc : new String[] {"L" + infoLookup + ";", "L" + getterProvider + ";"}) {
            t.registerTypedFieldStaticBridge(ops, "lookupProvider", desc, REGISTRY_OPS, "lookupProvider",
                    "(L" + ops + ";)L" + getterProvider + ";", null, null);
        }
        for (String owner : new String[] {adapter, lookupProvider}) {
            t.registerTypedFieldStaticBridge(owner, "lookupProvider", lookup, REGISTRY_OPS, "adaptedProvider",
                    "(" + lookup + ")" + lookup, null, null);
        }
    }

    // 26.4 sends no hashed seed or debug flag when a player spawns; biome zoom no longer needs the seed.
    private static void registerSpawnInfo(RetromodTransformer t) {
        String info = "L" + SPAWN_INFO + ";";
        t.registerConstructorRedirect(SPAWN_INFO, SPAWN_OLD + "V", HELPER, "newSpawnInfo", SPAWN_OLD + info);
        t.registerMethodRedirect(SPAWN_INFO, "seed", "()J", HELPER, "spawnSeed", "(" + info + ")J", true);
        t.registerMethodRedirect(SPAWN_INFO, "isDebug", "()Z", HELPER, "spawnIsDebug", "(" + info + ")Z", true);
        // A listener cookie gained the client's debug info; 26.4 starts every connection with a fresh one, and so does this.
        String debugInfo = "net/minecraft/server/network/ClientDebugInfo";
        String cookie = "Lcom/mojang/authlib/GameProfile;ILnet/minecraft/server/level/ClientInformation;Z";
        t.registerSuperConstructorAdapter("net/minecraft/server/network/CommonListenerCookie", "(" + cookie + ")V",
                "(" + cookie + "L" + debugInfo + ";)V", mv -> {
                    mv.visitTypeInsn(NEW, debugInfo);
                    mv.visitInsn(DUP);
                    mv.visitMethodInsn(INVOKESPECIAL, debugInfo, "<init>", "()V", false);
                });
    }

    /** The bodies behind the redirects above. */
    public static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        MethodVisitor ide = method(cw, "isRunningInIde", "()Z");
        ide.visitInsn(ICONST_0);
        end(ide, IRETURN);
        MethodVisitor pause = method(cw, "pauseInIde", "(Ljava/lang/Throwable;)Ljava/lang/Throwable;");
        pause.visitVarInsn(ALOAD, 0);
        end(pause, ARETURN);
        for (String desc : new String[] {"(Ljava/lang/String;)V", "(Ljava/lang/String;Ljava/lang/Throwable;)V"}) {
            MethodVisitor log = method(cw, "logAndPauseIfInIde", desc);
            log.visitLdcInsn("Minecraft");
            // The host's SLF4J, named at runtime so the shaded release jar keeps it.
            String logger = HostLibraryNames.SLF4J_PACKAGE + "/Logger";
            log.visitMethodInsn(INVOKESTATIC, HostLibraryNames.SLF4J_PACKAGE + "/LoggerFactory", "getLogger",
                    "(Ljava/lang/String;)L" + logger + ";", false);
            log.visitVarInsn(ALOAD, 0);
            if (desc.contains("Throwable")) log.visitVarInsn(ALOAD, 1);
            log.visitMethodInsn(INVOKEINTERFACE, logger, "error", desc, true);
            end(log, RETURN);
        }
        MethodVisitor empty = method(cw, "isEmpty", "(L" + COLLECTOR + ";)Z");
        empty.visitVarInsn(ALOAD, 0);
        empty.visitMethodInsn(INVOKEVIRTUAL, COLLECTOR, "hasAnyProblems", "()Z", false);
        empty.visitInsn(ICONST_1);
        empty.visitInsn(IXOR);
        end(empty, IRETURN);
        MethodVisitor parse = method(cw, "parseFully", "(L" + TAG_PARSER + ";" + READER + ")Ljava/lang/Object;");
        parse.visitVarInsn(ALOAD, 0);
        parse.visitVarInsn(ALOAD, 1);
        parse.visitMethodInsn(INVOKESTATIC, PARSER_STATE, "simple", "(" + READER + ")L" + PARSER_STATE + ";", true);
        parse.visitMethodInsn(INVOKEVIRTUAL, TAG_PARSER, "parseFully", "(L" + PARSER_STATE + ";)Ljava/lang/Object;", false);
        end(parse, ARETURN);
        generateItemsAndBlocks(cw);
        generateSpawnInfo(cw);
        generateStructure(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void generateItemsAndBlocks(ClassWriter cw) {
        MethodVisitor shears = method(cw, "createShearsTool", "()" + TOOL);
        shears.visitFieldInsn(GETSTATIC, "net/minecraft/core/registries/BuiltInRegistries", "REGISTRY", "Lnet/minecraft/core/Registry;");
        shears.visitMethodInsn(INVOKESTATIC, "net/minecraft/core/RegistryAccess", "fromRegistryOfRegistries",
                "(Lnet/minecraft/core/Registry;)Lnet/minecraft/core/RegistryAccess$Frozen;", true);
        shears.visitMethodInsn(INVOKESTATIC, SHEARS, "createToolProperties", "(Lnet/minecraft/core/HolderGetter$Provider;)" + TOOL, false);
        end(shears, ARETURN);
        MethodVisitor recipes = method(cw, "getNumberOfVisibleRecipes", "(L" + STONECUTTER + ";)I");
        recipes.visitVarInsn(ALOAD, 0);
        String set = "net/minecraft/world/item/crafting/SelectableRecipe$SingleInputSet";
        recipes.visitMethodInsn(INVOKEVIRTUAL, STONECUTTER, "getVisibleRecipes", "()L" + set + ";", false);
        recipes.visitMethodInsn(INVOKEVIRTUAL, set, "size", "()I", false);
        end(recipes, IRETURN);
        MethodVisitor drops = method(cw, "getDrops", "(" + DROPS_ARGS + ")Ljava/util/List;");
        for (int slot = 0; slot < 4; slot++) drops.visitVarInsn(ALOAD, slot);
        drops.visitInsn(ACONST_NULL);
        drops.visitFieldInsn(GETSTATIC, "net/minecraft/world/item/ItemStack", "EMPTY", "Lnet/minecraft/world/item/ItemStack;");
        drops.visitMethodInsn(INVOKESTATIC, BLOCK, "getDrops",
                "(" + DROPS_ARGS + "Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/item/ItemInstance;)Ljava/util/List;", false);
        end(drops, ARETURN);
    }

    private static void generateSpawnInfo(ClassWriter cw) {
        String info = "L" + SPAWN_INFO + ";";
        MethodVisitor create = method(cw, "newSpawnInfo", SPAWN_OLD + info);
        create.visitTypeInsn(NEW, SPAWN_INFO);
        create.visitInsn(DUP);
        // Slots: holder 0, key 1, seed 2 and 3, game type 4, previous 5, debug 6, flat 7, death 8, portal 9, sea 10.
        create.visitVarInsn(ALOAD, 0);
        create.visitVarInsn(ALOAD, 1);
        create.visitVarInsn(ALOAD, 4);
        create.visitVarInsn(ALOAD, 5);
        create.visitVarInsn(ILOAD, 7);
        create.visitVarInsn(ALOAD, 8);
        create.visitVarInsn(ILOAD, 9);
        create.visitVarInsn(ILOAD, 10);
        create.visitMethodInsn(INVOKESPECIAL, SPAWN_INFO, "<init>", SPAWN_NEW + "V", false);
        end(create, ARETURN);
        MethodVisitor seed = method(cw, "spawnSeed", "(" + info + ")J");
        seed.visitInsn(LCONST_0);
        end(seed, LRETURN);
        MethodVisitor debug = method(cw, "spawnIsDebug", "(" + info + ")Z");
        debug.visitInsn(ICONST_0);
        end(debug, IRETURN);
    }

    // Slots: structure 0, holder 1, level 2, registries 3, generator 4, biomes 5, sampler 6, random 7, templates 8, seed 9 and 10,
    // chunk 11, references 12, height 13, biome test 14.
    private static void generateStructure(ClassWriter cw) {
        MethodVisitor mv = method(cw, "generateStructure", "(L" + STRUCTURE + ";" + OLD_GENERATE.substring(1));
        for (int slot = 0; slot <= 8; slot++) mv.visitVarInsn(ALOAD, slot);
        mv.visitVarInsn(LLOAD, 9);
        mv.visitVarInsn(ALOAD, 11);
        mv.visitVarInsn(ALOAD, 13);
        mv.visitVarInsn(ALOAD, 14);
        mv.visitMethodInsn(INVOKEVIRTUAL, STRUCTURE, "generate", NEW_GENERATE, false);
        org.objectweb.asm.Label done = new org.objectweb.asm.Label();
        mv.visitInsn(DUP);
        mv.visitJumpInsn(IFNULL, done);
        mv.visitInsn(DUP);
        mv.visitVarInsn(ILOAD, 12);
        mv.visitMethodInsn(INVOKEVIRTUAL, START, "setReferences", "(I)V", false);
        mv.visitLabel(done);
        mv.visitFrame(F_SAME1, 0, null, 1, new Object[] {START});
        end(mv, ARETURN);
    }

    private static MethodVisitor method(ClassWriter cw, String name, String desc) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, name, desc, null, null);
        mv.visitCode();
        return mv;
    }

    private static void end(MethodVisitor mv, int returnOpcode) {
        mv.visitInsn(returnOpcode);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }
}
