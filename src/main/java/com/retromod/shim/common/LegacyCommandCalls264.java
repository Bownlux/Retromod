/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.nio.charset.StandardCharsets;

import static org.objectweb.asm.Opcodes.*;

/** 26.3 command calls 26.4 reshaped: factories that took a build context, the key arguments, the dispatcher getter, and game rules. */
public final class LegacyCommandCalls264 {

    static final String HELPER = "com/retromod/generated/LegacyCommandCalls264";
    // The suggestion bodies, apart so that only a mod that names them makes the game load 26.4's suggestion classes.
    static final String SUGGESTIONS = "com/retromod/generated/LegacySuggestions264";
    static final String DISPATCHER_HELPER = RebuiltApiClasses.ROOT + "minecraft/commands/LegacyCommandDispatcher264";
    // The old parse results a rebuilt hook on 26.4's static performCommand hands the mod (MixinCommandHooks264).
    public static final String PARSE_RESULTS_HELPER = RebuiltApiClasses.ROOT + "minecraft/commands/LegacyCommandParseResults264";
    private static final String ARGS = "net/minecraft/commands/arguments/";
    private static final String CONTEXT = "Lnet/minecraft/commands/CommandBuildContext;";
    private static final String ARGUMENT_TYPE = "Lcom/mojang/brigadier/arguments/ArgumentType;";
    private static final String KEY = "Lnet/minecraft/resources/ResourceKey;";
    private static final String GAME_RULE = "net/minecraft/world/level/gamerules/GameRule";
    private static final String CONTEXT_FREE = ARGS + "SerializableArgument$ContextFree";
    private static final String WRAPPER = ARGS + "SerializableArgument$BrigadierWrapper";
    // The game rule constructor after its argument parameter, the same on 26.3 and 26.4.
    private static final String RULE_TAIL = "Lnet/minecraft/world/level/gamerules/GameRules$VisitorCaller;Lcom/mojang/serialization/Codec;"
            + "Ljava/util/function/ToIntFunction;Ljava/lang/Object;Lnet/minecraft/world/flag/FeatureFlagSet;";
    private static final String RULE_HEAD = "Lnet/minecraft/world/level/gamerules/GameRuleCategory;Lnet/minecraft/world/level/gamerules/GameRuleType;";
    // 26.3's key arguments, which 26.4 removed for the holder-parsing ResourceArgument and ResourceOrTagArgument.
    private static final String OR_TAG_KEY = ARGS + "ResourceOrTagKeyArgument";
    private static final String KEY_ARGUMENT = ARGS + "ResourceKeyArgument";
    static final String KEYS = RebuiltApiClasses.ROOT + "minecraft/commands/arguments/LegacyResourceOrTagKeys264";
    static final String KEY_RESULT = RebuiltApiClasses.ROOT + "minecraft/commands/arguments/LegacyResourceOrTagKeyResult";
    private static final String LOOKUP_ARGS = "Lcom/mojang/brigadier/context/CommandContext;Ljava/lang/String;" + KEY
            + "Lcom/mojang/brigadier/exceptions/DynamicCommandExceptionType;";
    private static final String REFERENCE = "Lnet/minecraft/core/Holder$Reference;";

    // The factories that took a CommandBuildContext and now take none, read from the 26.3 and 26.4 jars:
    // owner, name, the arguments after the context, and the class 26.3 returned. Each returns a brigadier wrapper now.
    static final String[][] CONTEXT_FACTORIES = {
        {"ComponentArgument", "textComponent", "", "ComponentArgument"},
        {"ParticleArgument", "particle", "", "ParticleArgument"},
        {"ResourceArgument", "resource", KEY, "ResourceArgument"},
        {"ResourceOrTagArgument", "resourceOrTag", KEY, "ResourceOrTagArgument"},
        {"ResourceSelectorArgument", "resourceSelector", KEY, "ResourceSelectorArgument"},
        {"StyleArgument", "style", "", "StyleArgument"},
        {"blocks/BlockPredicateArgument", "blockPredicate", "", "blocks/BlockPredicateArgument"},
        {"blocks/BlockStateArgument", "block", "", "blocks/BlockStateArgument"},
        {"item/ItemArgument", "item", "", "item/ItemArgument"},
        {"item/ItemPredicateArgument", "itemPredicate", "", "item/ItemPredicateArgument"},
    };

    private static final String SCORE_HOLDERS = ARGS + "ScoreHolderArgument";
    private static final String SOURCE = "net/minecraft/commands/CommandSourceStack";
    private static final String COMMAND_CONTEXT = "Lcom/mojang/brigadier/context/CommandContext;Ljava/lang/String;";
    // The 26.3 lookups without a wildcard: name, the 26.4 wildcard constant they meant, return, helper name.
    static final String[][] SCORE_HOLDER_LOOKUPS = {
        {"getNames", "EMPTY_WILDCARD", "Ljava/util/Collection;", "scoreHolderNames"},
        {"getNamesWithDefaultWildcard", "TRACKED_PLAYERS_WILDCARD", "Ljava/util/Collection;", "trackedScoreHolderNames"},
        {"getName", "EMPTY_WILDCARD", "Lnet/minecraft/world/scores/ScoreHolder;", "scoreHolderName"},
    };

    static final String RULES_ADAPTER = "legacy-command-rules-264";
    private static final String OLD_RULE_INIT = "(" + RULE_HEAD + ARGUMENT_TYPE + RULE_TAIL + ")V";

    private LegacyCommandCalls264() {}

    /** Registers the repairs; the 26.4 shim calls this, so 26.3 and older hosts keep their own commands. */
    public static void register(RetromodTransformer t) {
        t.registerSyntheticClass(HELPER, generateHelper());
        // Each factory's helper drops the context, and its brigadier wrapper passes on uncast, as 26.4's own factories' do.
        for (String[] factory : CONTEXT_FACTORIES) {
            String oldDesc = "(" + CONTEXT + factory[2] + ")L" + ARGS + factory[3] + ";";
            t.registerUncastReturnRedirect(ARGS + factory[0], factory[1], oldDesc, HELPER, factory[1],
                    "(" + CONTEXT + factory[2] + ")" + ARGUMENT_TYPE);
        }
        // 26.3's unbounded time() took the name unboundedTime.
        String time = ARGS + "TimeArgument";
        t.registerUncastReturnRedirect(time, "time", "()L" + time + ";", time, "unboundedTime", "()" + ARGUMENT_TYPE);
        // Where a mod uses one of these results as the argument class itself, it gets that class back.
        LegacyRetypedValues264.register(t);
        // The server keeps its command tree only in its parse box now.
        RebuiltApiClasses.registerTree(t, DISPATCHER_HELPER);
        RebuiltApiClasses.registerTree(t, PARSE_RESULTS_HELPER);
        t.registerMethodRedirect("net/minecraft/commands/Commands", "getDispatcher", "()Lcom/mojang/brigadier/CommandDispatcher;",
                DISPATCHER_HELPER, "getDispatcher", "(Ljava/lang/Object;)Lcom/mojang/brigadier/CommandDispatcher;", true);
        // A game rule's argument is a 26.4 context-free argument, not a brigadier type.
        t.registerConstructorRedirect(GAME_RULE, OLD_RULE_INIT, HELPER, "gameRule",
                "(" + RULE_HEAD + ARGUMENT_TYPE + RULE_TAIL + ")L" + GAME_RULE + ";");
        // Retromod's rebuilt old rule registration builds rules the same way, and host code takes no constructor redirects.
        t.registerHostCodeAdapter(RULES_ADAPTER, LegacyCommandCalls264::contextFreeRules);
        registerKeyArguments(t);
        registerSuggestions(t);
        // A build context holds only features now; the registries come from the parse context.
        String context = "net/minecraft/commands/CommandBuildContext";
        String flags = "Lnet/minecraft/world/flag/FeatureFlagSet;";
        t.registerMethodRedirect(context, "simple", "(Lnet/minecraft/core/HolderLookup$Provider;" + flags + ")L" + context + ";", HELPER,
                "simpleContext", "(Lnet/minecraft/core/HolderLookup$Provider;" + flags + ")L" + context + ";");
        // Score holder lookups name their wildcard now; the old two-argument forms used none or the tracked players.
        for (String[] lookup : SCORE_HOLDER_LOOKUPS) {
            t.registerMethodRedirect(SCORE_HOLDERS, lookup[0], "(" + COMMAND_CONTEXT + ")" + lookup[2], HELPER, lookup[3],
                    "(" + COMMAND_CONTEXT + ")" + lookup[2]);
        }
        // The command source lost its player name list; the server still has it.
        t.registerMethodRedirect(SOURCE, "getOnlinePlayerNames", "()Ljava/util/Collection;", HELPER, "onlinePlayerNames",
                "(L" + SOURCE + ";)Ljava/util/Collection;", true);
    }

    // 26.4 keeps its built-in suggestions as custom suggestions; a plain provider passes on as it is, and the
    // argument builder wraps it where it is used.
    private static void registerSuggestions(RetromodTransformer t) {
        t.registerSyntheticClass(SUGGESTIONS, generateSuggestions());
        String suggestions = "net/minecraft/commands/suggestions/";
        String provider = "Lcom/mojang/brigadier/suggestion/SuggestionProvider;";
        String[][] builtIns = {
            {"AVAILABLE_SOUNDS", "SuggestAvailableSounds", "suggestAvailableSounds"},
            {"SUMMONABLE_ENTITIES", "SuggestSummonableEntities", "suggestSummonableEntities"},
            {"POST_EFFECTS", "SuggestPostEffects", "suggestPostEffects"},
        };
        // Each read and call is registered under the 26.3 owner and the owner the class move gives it.
        for (String owner : new String[] {"net/minecraft/commands/synchronization/SuggestionProviders", suggestions + "SuggestionProviders"}) {
            for (String[] builtIn : builtIns) {
                t.registerStandInStaticFieldBridge(owner, builtIn[0], suggestions + builtIn[1], builtIn[2], "()" + provider);
            }
            t.registerStandInStaticFieldBridge(owner, "ASK_SERVER", SUGGESTIONS, "askServer", "()" + provider);
            t.registerMethodRedirect(owner, "register", "(Lnet/minecraft/resources/Identifier;" + provider + ")" + provider, SUGGESTIONS,
                    "registerSuggestion", "(Lnet/minecraft/resources/Identifier;" + provider + ")" + provider);
            t.registerMethodRedirect(owner, "cast", "(" + provider + ")" + provider, SUGGESTIONS, "castSuggestion", "(" + provider + ")" + provider);
        }
    }

    // The key arguments parse with 26.4's holder arguments; old readers get keys, and the old result type lives on.
    private static void registerKeyArguments(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, KEYS);
        t.registerClassRedirect(OR_TAG_KEY + "$Result", KEY_RESULT);
        String result = "L" + OR_TAG_KEY + "$Result;";
        t.registerUncastReturnRedirect(OR_TAG_KEY, "resourceOrTagKey", "(" + KEY + ")L" + OR_TAG_KEY + ";",
                ARGS + "ResourceOrTagArgument", "resourceOrTag", "(" + KEY + ")" + ARGUMENT_TYPE);
        t.registerMethodRedirect(OR_TAG_KEY, "getResourceOrTagKey", "(" + LOOKUP_ARGS + ")" + result, HELPER,
                "getResourceOrTagKey", "(" + LOOKUP_ARGS + ")L" + KEY_RESULT + ";");
        // LocateCommand's helpers took the key result; the message keeps the old result's own text.
        String locate = "net/minecraft/server/commands/LocateCommand";
        String show = "(Lnet/minecraft/commands/CommandSourceStack;%RLnet/minecraft/core/BlockPos;Lcom/mojang/datafixers/util/Pair;"
                + "Ljava/lang/String;ZLjava/time/Duration;)I";
        t.registerMethodRedirect(locate, "showLocateResult", show.replace("%R", result), KEYS, "showLocateResult",
                show.replace("%R", "L" + KEY_RESULT + ";"));
        String holders = "(%RLnet/minecraft/core/Registry;)Ljava/util/Optional;";
        t.registerMethodRedirect(locate, "getHolders", holders.replace("%R", result), KEYS, "getHolders",
                holders.replace("%R", "L" + KEY_RESULT + ";"));
        // A key argument parses as a resource argument; its key reader takes the parsed holder's key.
        t.registerUncastReturnRedirect(KEY_ARGUMENT, "key", "(" + KEY + ")L" + KEY_ARGUMENT + ";", ARGS + "ResourceArgument",
                "resource", "(" + KEY + ")" + ARGUMENT_TYPE);
        t.registerMethodRedirect(KEY_ARGUMENT, "getRegistryKey", "(" + LOOKUP_ARGS + ")" + KEY, HELPER, "getRegistryKey",
                "(" + LOOKUP_ARGS + ")" + KEY);
        String getter = "(Lcom/mojang/brigadier/context/CommandContext;Ljava/lang/String;)" + REFERENCE;
        for (String name : new String[] {"getStructure", "getStructureTemplatePool"}) {
            t.registerMethodRedirect(KEY_ARGUMENT, name, getter, ARGS + "ResourceArgument", name, getter);
        }
    }

    /** A Retromod class that builds a game rule from a brigadier type builds it from the context-free form instead. */
    public static byte[] contextFreeRules(byte[] classBytes) {
        if (classBytes == null || !new String(classBytes, StandardCharsets.ISO_8859_1).contains(OLD_RULE_INIT)) return classBytes;
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        boolean changed = false;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof MethodInsnNode call && call.getOpcode() == INVOKESPECIAL && call.owner.equals(GAME_RULE)
                        && call.name.equals("<init>") && call.desc.equals(OLD_RULE_INIT)) {
                    convertRuleArgument(method, call);
                    changed = true;
                }
            }
        }
        if (!changed) return classBytes;
        // The added locals live only between two instructions, so the class keeps its own stack map frames.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    // The five arguments after the brigadier type wait in fresh locals while the type is converted, then go back.
    private static void convertRuleArgument(MethodNode method, MethodInsnNode call) {
        int first = method.maxLocals;
        method.maxLocals += 5;
        InsnList convert = new InsnList();
        for (int slot = first + 4; slot >= first; slot--) convert.add(new VarInsnNode(ASTORE, slot));
        convert.add(new MethodInsnNode(INVOKESTATIC, HELPER, "contextFree", "(" + ARGUMENT_TYPE + ")L" + CONTEXT_FREE + ";", false));
        for (int slot = first; slot <= first + 4; slot++) convert.add(new VarInsnNode(ALOAD, slot));
        method.instructions.insertBefore(call, convert);
        call.desc = "(" + RULE_HEAD + "L" + CONTEXT_FREE + ";" + RULE_TAIL + ")V";
    }

    /** The bodies behind the redirects above. */
    public static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        for (String[] factory : CONTEXT_FACTORIES) {
            String helperDesc = "(" + CONTEXT + factory[2] + ")" + ARGUMENT_TYPE;
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, factory[1], helperDesc, null, null);
            mv.visitCode();
            // The context is not needed: 26.4 reads registries from the parse context when a command runs.
            if (!factory[2].isEmpty()) mv.visitVarInsn(ALOAD, 1);
            mv.visitMethodInsn(INVOKESTATIC, ARGS + factory[0], factory[1], "(" + factory[2] + ")" + ARGUMENT_TYPE, false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        generateGameRule(cw);
        generateContextFree(cw);
        generateKeyReaders(cw);
        generateSimpleContext(cw);
        generateScoreHolders(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** askServer, registerSuggestion and castSuggestion. */
    public static byte[] generateSuggestions() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, SUGGESTIONS, null, "java/lang/Object", null);
        String provider = "Lcom/mojang/brigadier/suggestion/SuggestionProvider;";
        MethodVisitor ask = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "askServer", "()" + provider, null, null);
        ask.visitCode();
        ask.visitFieldInsn(GETSTATIC, "net/minecraft/commands/suggestions/AskServer", "INSTANCE", "Lnet/minecraft/commands/suggestions/AskServer;");
        ask.visitMethodInsn(INVOKEINTERFACE, "net/minecraft/commands/suggestions/CustomSuggestion", "toBrigadier", "()" + provider, true);
        ask.visitInsn(ARETURN);
        ask.visitMaxs(0, 0);
        ask.visitEnd();
        // register named a provider for the client to ask about; 26.4's argument builder makes that wrapper itself.
        MethodVisitor register = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "registerSuggestion",
                "(Lnet/minecraft/resources/Identifier;" + provider + ")" + provider, null, null);
        register.visitCode();
        register.visitVarInsn(ALOAD, 1);
        register.visitInsn(ARETURN);
        register.visitMaxs(0, 0);
        register.visitEnd();
        MethodVisitor cast = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "castSuggestion", "(" + provider + ")" + provider, null, null);
        cast.visitCode();
        cast.visitVarInsn(ALOAD, 0);
        cast.visitInsn(ARETURN);
        cast.visitMaxs(0, 0);
        cast.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void generateSimpleContext(ClassWriter cw) {
        String context = "Lnet/minecraft/commands/CommandBuildContext;";
        MethodVisitor simple = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "simpleContext",
                "(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/world/flag/FeatureFlagSet;)" + context, null, null);
        simple.visitCode();
        simple.visitVarInsn(ALOAD, 1);
        simple.visitMethodInsn(INVOKESTATIC, "net/minecraft/commands/CommandBuildContext", "simple",
                "(Lnet/minecraft/world/flag/FeatureFlagSet;)" + context, true);
        simple.visitInsn(ARETURN);
        simple.visitMaxs(0, 0);
        simple.visitEnd();
    }

    // Each old lookup passes the wildcard it meant; the online names come from the server, as 26.3's did.
    private static void generateScoreHolders(ClassWriter cw) {
        String wildcard = "L" + SCORE_HOLDERS + "$WildcardSupplier;";
        for (String[] lookup : SCORE_HOLDER_LOOKUPS) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, lookup[3], "(" + COMMAND_CONTEXT + ")" + lookup[2], null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitVarInsn(ALOAD, 1);
            mv.visitFieldInsn(GETSTATIC, SCORE_HOLDERS, lookup[1], wildcard);
            String found = lookup[0].equals("getName") ? "getName" : "getNames";
            mv.visitMethodInsn(INVOKESTATIC, SCORE_HOLDERS, found, "(" + COMMAND_CONTEXT + wildcard + ")" + lookup[2], false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        MethodVisitor names = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "onlinePlayerNames", "(L" + SOURCE + ";)Ljava/util/Collection;", null, null);
        names.visitCode();
        names.visitTypeInsn(NEW, "java/util/ArrayList");
        names.visitInsn(DUP);
        names.visitVarInsn(ALOAD, 0);
        names.visitMethodInsn(INVOKEVIRTUAL, SOURCE, "getServer", "()Lnet/minecraft/server/MinecraftServer;", false);
        names.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/server/MinecraftServer", "getPlayerNames", "()[Ljava/lang/String;", false);
        names.visitMethodInsn(INVOKESTATIC, "java/util/Arrays", "asList", "([Ljava/lang/Object;)Ljava/util/List;", false);
        names.visitMethodInsn(INVOKESPECIAL, "java/util/ArrayList", "<init>", "(Ljava/util/Collection;)V", false);
        names.visitInsn(ARETURN);
        names.visitMaxs(0, 0);
        names.visitEnd();
    }

    // The key readers: each reads 26.4's holder argument, whose own error covers a wrong registry, then takes keys.
    private static void generateKeyReaders(ClassWriter cw) {
        String lookup = "(Lcom/mojang/brigadier/context/CommandContext;Ljava/lang/String;" + KEY + ")";
        MethodVisitor orTag = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getResourceOrTagKey", "(" + LOOKUP_ARGS + ")L" + KEY_RESULT + ";",
                null, null);
        orTag.visitCode();
        for (int slot = 0; slot < 3; slot++) orTag.visitVarInsn(ALOAD, slot);
        String holderResult = "L" + ARGS + "ResourceOrTagArgument$Result;";
        orTag.visitMethodInsn(INVOKESTATIC, ARGS + "ResourceOrTagArgument", "getResourceOrTag", lookup + holderResult, false);
        orTag.visitMethodInsn(INVOKESTATIC, KEYS, "fromHolders", "(" + holderResult + ")L" + KEY_RESULT + ";", false);
        orTag.visitInsn(ARETURN);
        orTag.visitMaxs(0, 0);
        orTag.visitEnd();
        MethodVisitor key = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "getRegistryKey", "(" + LOOKUP_ARGS + ")" + KEY, null, null);
        key.visitCode();
        for (int slot = 0; slot < 3; slot++) key.visitVarInsn(ALOAD, slot);
        key.visitMethodInsn(INVOKESTATIC, ARGS + "ResourceArgument", "getResource", lookup + REFERENCE, false);
        key.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/core/Holder$Reference", "key", "()" + KEY, false);
        key.visitInsn(ARETURN);
        key.visitMaxs(0, 0);
        key.visitEnd();
    }

    // new GameRule(category, type, brigadierType, ...) as new GameRule(category, type, contextFree(brigadierType), ...).
    private static void generateGameRule(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "gameRule",
                "(" + RULE_HEAD + ARGUMENT_TYPE + RULE_TAIL + ")L" + GAME_RULE + ";", null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, GAME_RULE);
        mv.visitInsn(DUP);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ALOAD, 2);
        mv.visitMethodInsn(INVOKESTATIC, HELPER, "contextFree", "(" + ARGUMENT_TYPE + ")L" + CONTEXT_FREE + ";", false);
        for (int slot = 3; slot <= 7; slot++) mv.visitVarInsn(ALOAD, slot);
        mv.visitMethodInsn(INVOKESPECIAL, GAME_RULE, "<init>", "(" + RULE_HEAD + "L" + CONTEXT_FREE + ";" + RULE_TAIL + ")V", false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    // The 26.4 argument for a 26.3 game rule's brigadier type: booleans and bounded integers, as vanilla's rules use.
    private static void generateContextFree(ClassWriter cw) {
        String bool = "com/mojang/brigadier/arguments/BoolArgumentType";
        String ints = "com/mojang/brigadier/arguments/IntegerArgumentType";
        String bounds = "net/minecraft/advancements/predicates/MinMaxBounds$Bounds";
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "contextFree", "(" + ARGUMENT_TYPE + ")L" + CONTEXT_FREE + ";",
                null, null);
        mv.visitCode();
        Label notBool = new Label();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(INSTANCEOF, bool);
        mv.visitJumpInsn(IFEQ, notBool);
        mv.visitFieldInsn(GETSTATIC, ARGS + "BooleanArgument", "INSTANCE", "L" + ARGS + "BooleanArgument;");
        mv.visitInsn(ARETURN);
        mv.visitLabel(notBool);
        mv.visitFrame(F_SAME, 0, null, 0, null);
        Label notInt = new Label();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(INSTANCEOF, ints);
        mv.visitJumpInsn(IFEQ, notInt);
        mv.visitTypeInsn(NEW, ARGS + "IntegerArgument");
        mv.visitInsn(DUP);
        for (String bound : new String[] {"getMinimum", "getMaximum"}) {
            mv.visitVarInsn(ALOAD, 0);
            mv.visitTypeInsn(CHECKCAST, ints);
            mv.visitMethodInsn(INVOKEVIRTUAL, ints, bound, "()I", false);
            mv.visitMethodInsn(INVOKESTATIC, "java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;", false);
        }
        mv.visitMethodInsn(INVOKESTATIC, bounds, "between", "(Ljava/lang/Comparable;Ljava/lang/Comparable;)L" + bounds + ";", false);
        mv.visitMethodInsn(INVOKESPECIAL, ARGS + "IntegerArgument", "<init>", "(L" + bounds + ";)V", false);
        mv.visitInsn(ARETURN);
        mv.visitLabel(notInt);
        mv.visitFrame(F_SAME, 0, null, 0, null);
        // A type another mod already wrapped for 26.4 hands back its own argument when that argument needs no context.
        Label unknown = new Label();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(INSTANCEOF, WRAPPER);
        mv.visitJumpInsn(IFEQ, unknown);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(CHECKCAST, WRAPPER);
        mv.visitMethodInsn(INVOKEINTERFACE, WRAPPER, "argument", "()L" + ARGS + "SerializableArgument;", true);
        mv.visitTypeInsn(INSTANCEOF, CONTEXT_FREE);
        mv.visitJumpInsn(IFEQ, unknown);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(CHECKCAST, WRAPPER);
        mv.visitMethodInsn(INVOKEINTERFACE, WRAPPER, "argument", "()L" + ARGS + "SerializableArgument;", true);
        mv.visitTypeInsn(CHECKCAST, CONTEXT_FREE);
        mv.visitInsn(ARETURN);
        mv.visitLabel(unknown);
        mv.visitFrame(F_SAME, 0, null, 0, null);
        mv.visitTypeInsn(NEW, "java/lang/IllegalArgumentException");
        mv.visitInsn(DUP);
        mv.visitLdcInsn("A game rule built for 26.3 uses the command argument ");
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKEVIRTUAL, "java/lang/Object", "getClass", "()Ljava/lang/Class;", false);
        mv.visitMethodInsn(INVOKEVIRTUAL, "java/lang/Class", "getName", "()Ljava/lang/String;", false);
        mv.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "concat", "(Ljava/lang/String;)Ljava/lang/String;", false);
        mv.visitLdcInsn(", which 26.4 game rules cannot hold. Only boolean and integer rules carry over. "
                + "Report this with the mod and its version.");
        mv.visitMethodInsn(INVOKEVIRTUAL, "java/lang/String", "concat", "(Ljava/lang/String;)Ljava/lang/String;", false);
        mv.visitMethodInsn(INVOKESPECIAL, "java/lang/IllegalArgumentException", "<init>", "(Ljava/lang/String;)V", false);
        mv.visitInsn(ATHROW);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }
}
