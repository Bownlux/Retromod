/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.forge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.shim.common.LegacyFluidBuckets264;
import com.retromod.shim.common.LegacyOverrides264Adapter;
import com.retromod.shim.common.RebuiltApiClasses;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Bridges the Forge API that Forge 67 (Minecraft 26.4) removed where Forge moved the job elsewhere. */
public final class LegacyForge264Bridge {

    static final String LOADING_CONTEXT = "net/minecraftforge/fml/ModLoadingContext";
    static final String JAVA_CONTEXT = "net/minecraftforge/fml/javafmlmod/FMLJavaModLoadingContext";
    static final String BUS = "net/minecraftforge/fml/common/Mod$EventBusSubscriber$Bus";
    static final String CONTEXTS = RebuiltApiClasses.ROOT + "forge/fml/LegacyModContexts";
    static final String CONFIG_SCREENS = RebuiltApiClasses.ROOT + "forge/fml/LegacyConfigScreens264";
    static final String MINECRAFT_FORGE = "net/minecraftforge/common/MinecraftForge";
    static final String USERNAME_CACHE = "net/minecraftforge/common/UsernameCache";
    static final String REBUILT_USERNAME_CACHE = RebuiltApiClasses.ROOT + "forge/common/LegacyUsernameCache264";
    static final String FORGE_FLUID = "net/minecraftforge/fluids/ForgeFlowingFluid";
    static final String REBUILT_FLUID = RebuiltApiClasses.ROOT + "forge/fluids/LegacyForgeFlowingFluid264";
    static final String OLD_BUCKET_GETTER = "()Lnet/minecraft/world/item/Item;";
    private static final String BUCKET_HELPER = "(Lnet/minecraft/world/level/material/Fluid;)Lnet/minecraft/world/item/Item;";
    static final String BLOCK_MODEL = "net/minecraftforge/client/extensions/IForgeBlockStateModel";
    static final String BLOCK_MODELS = RebuiltApiClasses.ROOT + "forge/client/model/LegacyForgeBlockModels264";
    static final String FORGE_BLOCK = "net/minecraftforge/common/extensions/IForgeBlock";
    static final String LEGACY_SOUND_TYPE = RebuiltApiClasses.ROOT + "minecraft/world/level/block/LegacySoundType";
    static final String FORGE_SOUND_TYPE = "net/minecraftforge/common/util/ForgeSoundType";
    static final String DEFERRED_SOUND_TYPE = RebuiltApiClasses.ROOT + "neoforge/common/util/LegacyDeferredSoundType";
    static final String SAPLING_GROW = "net/minecraftforge/event/level/SaplingGrowTreeEvent";
    static final String FEATURE_GROW = "net/minecraftforge/event/level/BlockFeatureGrowEvent";
    static final String REBUILT_GROW = RebuiltApiClasses.ROOT + "forge/event/LegacyBlockFeatureGrowEvent264";
    static final String COMMAND_EVENT = "net/minecraftforge/event/CommandEvent";
    static final String COMMAND_RESULTS = RebuiltApiClasses.ROOT + "forge/event/LegacyCommandEventResults264";
    static final String COMMAND = "net/minecraftforge/server/command/";
    static final String CLIENT_EVENT = "net/minecraftforge/client/event/";
    static final String CLIENT_REGISTRIES = RebuiltApiClasses.ROOT + "forge/client/registries/";
    /** The rebuilt class whose {@code install()} posts this jar's stand-ins while Forge fills its client registries. */
    static final String INSTALLER = CLIENT_REGISTRIES + "LegacyClientRegistrations264";
    /** Each removed client registration event and the stand-in it becomes. */
    static final Map<String, String> CLIENT_EVENTS = clientEvents();
    static final String HOOK_KEY = "legacy-client-registries-forge-264";
    static final String HUD = "net/minecraft/client/gui/Hud";
    static final String OLD_HUD_DRAW = "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V";
    static final String HUD_ADAPTER = "forge-hud-draw-264";
    /** The first Forge host checked to lack this API: Forge 67.0.0, for Minecraft 26.4. */
    public static final String FIRST_HOST = "26.4";

    private static final String L_CONTEXT = "L" + LOADING_CONTEXT + ";";
    private static final String L_JAVA_CONTEXT = "L" + JAVA_CONTEXT + ";";
    private static final String L_RESULTS = "Lcom/mojang/brigadier/ParseResults;";
    private static final String L_ARGUMENT = "Lcom/mojang/brigadier/arguments/ArgumentType;";

    private static final ModConstructorHooks.Call INSTALL =
            new ModConstructorHooks.Call(ModConstructorHooks.Position.HEAD, INSTALLER, "install", "()V", List.of());

    private LegacyForge264Bridge() {}

    private static Map<String, String> clientEvents() {
        Map<String, String> events = new LinkedHashMap<>();
        events.put(CLIENT_EVENT + "EntityRenderersEvent$RegisterRenderers", CLIENT_REGISTRIES + "LegacyRenderersEvent264");
        events.put(CLIENT_EVENT + "RegisterParticleProvidersEvent", CLIENT_REGISTRIES + "LegacyParticleProvidersEvent264");
        return events;
    }

    /** The Forge 26.4 shim calls this inside its host-code capture, so Retromod's own rebuilt classes take it too. */
    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        registerContexts(t, host);
        registerConfigScreens(t, host);
        registerUsernameCache(t, host);
        registerSoundType(t, host);
        registerLevelSounds(t, host);
        registerFluids(t, host);
        registerGrowEvent(t, host);
        registerCommandEvent(t, host);
        registerArguments(t, host);
        registerClientRegistries(t, host);
        registerBlockModels(t, host);
        registerHudDraw(t, host);
    }

    // Forge 67 passes each mod its context and keeps the active mod in ActiveModContainer; the static getters read it.
    static void registerContexts(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!ForgeHostMembers.lacksMethod(LOADING_CONTEXT, "get", "()" + L_CONTEXT, FIRST_HOST, host)) return;
        RebuiltApiClasses.registerTree(t, CONTEXTS);
        t.registerMethodRedirect(LOADING_CONTEXT, "get", "()" + L_CONTEXT, CONTEXTS, "get", "()" + L_CONTEXT);
        t.registerMethodRedirect(JAVA_CONTEXT, "get", "()" + L_JAVA_CONTEXT, CONTEXTS, "javaModContext", "()" + L_JAVA_CONTEXT);
        // A call through the Java context names it as the owner of the inherited member.
        for (String owner : new String[] {LOADING_CONTEXT, JAVA_CONTEXT}) {
            t.registerMethodRedirect(owner, "getActiveNamespace", "()Ljava/lang/String;",
                    CONTEXTS, "activeNamespace", "(" + L_CONTEXT + ")Ljava/lang/String;", true);
            t.registerMethodRedirect(owner, "setActiveContainer", "(Lnet/minecraftforge/fml/ModContainer;)V",
                    CONTEXTS, "setActiveContainer", "(" + L_CONTEXT + "Lnet/minecraftforge/fml/ModContainer;)V", true);
        }
        // Each value's bus group came from a supplier the enum held; Forge 67 asks the subscriber logic instead.
        t.registerMethodRedirect(BUS, "bus", "()Ljava/util/function/Supplier;",
                CONTEXTS, "bus", "(L" + BUS + ";)Ljava/util/function/Supplier;", true);
    }

    // MinecraftForge.registerConfigScreen moved to the screen factory, which takes the mod's context.
    static void registerConfigScreens(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!ForgeHostMembers.lacksMethod(MINECRAFT_FORGE, "registerConfigScreen", "(Ljava/util/function/Function;)V",
                FIRST_HOST, host)) return;
        RebuiltApiClasses.registerTree(t, CONFIG_SCREENS);
        for (String factory : List.of("Ljava/util/function/Function;", "Ljava/util/function/BiFunction;")) {
            t.registerMethodRedirect(MINECRAFT_FORGE, "registerConfigScreen", "(" + factory + ")V",
                    CONFIG_SCREENS, "registerConfigScreen", "(" + factory + ")V");
        }
    }

    // Forge 67 dropped its username cache; the server's name and id cache keeps the same names.
    static void registerUsernameCache(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!ForgeHostShape.matches(List.of(), List.of(USERNAME_CACHE), FIRST_HOST, host)) return;
        RebuiltApiClasses.registerTree(t, REBUILT_USERNAME_CACHE);
        t.registerClassRedirect(USERNAME_CACHE, REBUILT_USERNAME_CACHE);
    }

    // Forge 67 removed its sound type with vanilla's SoundType; Retromod's rebuilt one keeps the same suppliers.
    static void registerSoundType(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!ForgeHostShape.matches(List.of(), List.of(FORGE_SOUND_TYPE), FIRST_HOST, host)) return;
        RebuiltApiClasses.registerTree(t, DEFERRED_SOUND_TYPE);
        t.registerClassRedirect(FORGE_SOUND_TYPE, DEFERRED_SOUND_TYPE);
    }

    // Forge 67 asks a block for its sound set, or its holder, with the level. An old level-aware override answers
    // through bridges the overrides adapter adds, and an old call reaches whichever block answers.
    static void registerLevelSounds(RetromodTransformer t, Function<String, ClassNode> host) {
        String state = "net/minecraft/world/level/block/state/BlockState";
        String place = "Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/entity/Entity;";
        String oldType = "Lnet/minecraft/world/level/block/SoundType;";
        if (!ForgeHostMembers.lacksMethod(FORGE_BLOCK, "getSoundType", "(L" + state + ";" + place + ")" + oldType, FIRST_HOST,
                host)) return;
        LegacyOverrides264Adapter.registerForgeLevelSounds(t);
        // A call compiled against 26.3 names the old class until the class move rewrites it, so both spellings register.
        String rebuilt = "L" + LEGACY_SOUND_TYPE + ";";
        for (String type : List.of(oldType, rebuilt)) {
            t.registerMethodRedirect(state, "getSoundType", "(" + place + ")" + type, LegacyOverrides264Adapter.FORGE_SOUND_HOOKS,
                    "of", "(L" + state + ";" + place + ")" + rebuilt, true);
        }
    }

    // Forge 67 built ForgeFlowingFluid on 26.4's single fluid and dropped its source and flowing classes. An old
    // fluid keeps both forms as two such fluids, as NeoForge's rebuilt one does.
    static void registerFluids(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!ForgeHostShape.matches(List.of(), List.of(FORGE_FLUID + "$Source"), FIRST_HOST, host)) return;
        RebuiltApiClasses.registerTree(t, REBUILT_FLUID);
        for (String part : List.of("", "$Source", "$Flowing", "$Properties")) {
            t.registerClassRedirect(FORGE_FLUID + part, REBUILT_FLUID + part);
        }
        // Forge 67 kept the names ForgeFlowingFluid and its Properties for the new fluid, which the rebuilt one extends
        // and builds. Only a mod known to be older moves off them, so the rebuilt copy keeps the host's classes.
        t.limitClassRedirectToKnownModsBefore(FORGE_FLUID, FIRST_HOST);
        t.limitClassRedirectToKnownModsBefore(FORGE_FLUID + "$Properties", FIRST_HOST);
        // No fluid on Forge 67 has the old item getter, so an old call on Forge's fluid reads 26.4's bucket key through
        // the bucket helper the 26.4 core moves add, as a call on a vanilla fluid does. Both names register, since the
        // class move runs first for a mod known to be older.
        for (String owner : List.of(FORGE_FLUID, REBUILT_FLUID)) {
            for (String part : List.of("", "$Source", "$Flowing")) {
                t.registerMethodRedirect(owner + part, "getBucket", OLD_BUCKET_GETTER, LegacyFluidBuckets264.HELPER, "getBucket",
                        BUCKET_HELPER, true);
            }
        }
    }

    // Forge 67 removed the sapling growth event and its factory with no replacement. Old listeners and posters link
    // against a stand-in that never fires, and a post answers as if no listener changed anything.
    static void registerGrowEvent(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!ForgeHostShape.matches(List.of(), List.of(FEATURE_GROW, SAPLING_GROW), FIRST_HOST, host)) return;
        RebuiltApiClasses.registerTree(t, REBUILT_GROW);
        t.registerClassRedirect(SAPLING_GROW, REBUILT_GROW);
        t.registerClassRedirect(FEATURE_GROW, REBUILT_GROW);
        String args = "(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;"
                + "Lnet/minecraft/core/Holder;)";
        // Method redirects match after the class rename, but the old spellings register too, as the event bus bridge does.
        for (String event : List.of(SAPLING_GROW, FEATURE_GROW, REBUILT_GROW)) {
            t.registerMethodRedirect("net/minecraftforge/event/ForgeEventFactory", "blockGrowFeature", args + "L" + event + ";",
                    REBUILT_GROW, "blockGrowFeature", args + "L" + REBUILT_GROW + ";");
        }
    }

    // The command event carries 26.4's parse result and the command's source; old listeners read and replace old results.
    static void registerCommandEvent(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!ForgeHostMembers.lacksMethod(COMMAND_EVENT, "getParseResults", "()" + L_RESULTS, FIRST_HOST, host)) return;
        RebuiltApiClasses.registerTree(t, COMMAND_RESULTS);
        String event = "L" + COMMAND_EVENT + ";";
        t.registerMethodRedirect(COMMAND_EVENT, "getParseResults", "()" + L_RESULTS, COMMAND_RESULTS, "getParseResults",
                "(" + event + ")" + L_RESULTS, true);
        t.registerMethodRedirect(COMMAND_EVENT, "setParseResults", "(" + L_RESULTS + ")V", COMMAND_RESULTS, "setParseResults",
                "(" + event + L_RESULTS + ")V", true);
    }

    // The enum and mod id arguments became 26.4 serializable arguments; their factories hand out the brigadier form.
    static void registerArguments(RetromodTransformer t, Function<String, ClassNode> host) {
        String enumArgument = COMMAND + "EnumArgument";
        String modIdArgument = COMMAND + "ModIdArgument";
        String oldEnumDesc = "(Ljava/lang/Class;)L" + enumArgument + ";";
        if (!ForgeHostMembers.lacksMethod(enumArgument, "enumArgument", oldEnumDesc, FIRST_HOST, host)) return;
        // Old code hands the value straight to Commands.argument, so it keeps the brigadier type without a cast.
        t.registerUncastReturnRedirect(enumArgument, "enumArgument", oldEnumDesc, "(Ljava/lang/Class;)" + L_ARGUMENT);
        t.registerUncastReturnRedirect(modIdArgument, "modIdArgument", "()L" + modIdArgument + ";", "()" + L_ARGUMENT);
    }

    // Forge 67 dropped the renderer and particle registration events for 26.4's client registries, which Forge fills
    // through its register event. Each jar's copy of the stand-ins is posted while those registries fill.
    static void registerClientRegistries(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!ForgeHostShape.matches(List.of(), List.copyOf(CLIENT_EVENTS.keySet()), FIRST_HOST, host)) return;
        RebuiltApiClasses.registerTree(t, INSTALLER);
        for (Map.Entry<String, String> event : CLIENT_EVENTS.entrySet()) {
            RebuiltApiClasses.registerTree(t, event.getValue());
            t.registerClassRedirect(event.getKey(), event.getValue());
            // FML would put a mod-bus class's listener for the stand-in on the mod's own group, which refuses it.
            LegacyModBusEvents.registerRebuilt(t, event.getKey());
        }
        ModConstructorHooks.register(t, HOOK_KEY, LegacyForge264Bridge::clientRegistriesPlan);
    }

    /** The install call in each {@code @Mod} constructor of a jar whose original classes name an old event, or null. */
    static ModConstructorHooks.JarPlan clientRegistriesPlan(Map<String, byte[]> classes, Map<String, String> modIds) {
        for (byte[] original : classes.values()) {
            String text = new String(original, StandardCharsets.ISO_8859_1);
            for (String event : CLIENT_EVENTS.keySet()) {
                if (namesClass(text, event)) return (modClass, modId) -> List.of(INSTALL);
            }
        }
        return null;
    }

    // The exact class name: a nested class such as RegisterRenderers$Inner or a longer name does not count.
    private static boolean namesClass(String text, String name) {
        for (int at = text.indexOf(name); at >= 0; at = text.indexOf(name, at + 1)) {
            int next = at + name.length();
            if (next == text.length() || !isNamePart(text.charAt(next))) return true;
        }
        return false;
    }

    // A class name goes on with a letter, digit, '_' or '$'; a descriptor's ';' or the next constant's tag ends it.
    private static boolean isNamePart(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '$';
    }

    // Forge 67 reads a block's model data from the level and dropped the model-data forms of the block model calls.
    // Retromod's own old baked model adapter makes these calls on host models too, so they take the same answers.
    static void registerBlockModels(RetromodTransformer t, Function<String, ClassNode> host) {
        String data = "Lnet/minecraftforge/client/model/data/ModelData;";
        String collect = "(Lnet/minecraft/util/RandomSource;Ljava/util/List;" + data + ")V";
        if (!ForgeHostMembers.lacksMethod(BLOCK_MODEL, "collectParts", collect, FIRST_HOST, host)) return;
        RebuiltApiClasses.registerTree(t, BLOCK_MODELS);
        String place = "Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;"
                + "Lnet/minecraft/world/level/block/state/BlockState;";
        String material = "Lnet/minecraft/client/resources/model/sprite/Material$Baked;";
        // A call compiled against the vanilla model names it as the owner, since Forge patched the interface onto it.
        for (String owner : List.of(BLOCK_MODEL, "net/minecraft/client/renderer/block/dispatch/BlockStateModel")) {
            t.registerMethodRedirect(owner, "collectParts", collect, BLOCK_MODELS, "collectParts",
                    "(Ljava/lang/Object;" + collect.substring(1), true);
            t.registerMethodRedirect(owner, "particleMaterial", "(" + data + ")" + material, BLOCK_MODELS, "particleMaterial",
                    "(Ljava/lang/Object;" + data + ")" + material, true);
            t.registerMethodRedirect(owner, "getModelData", "(" + place + data + ")" + data, BLOCK_MODELS, "getModelData",
                    "(Ljava/lang/Object;" + place + data + ")" + data, true);
        }
    }

    // Retromod's rebuilt ForgeGui draws the HUD with the frame's timing, which 26.4's HUD reads from the extractor. Mods'
    // own calls take LegacyClientGui264's argument-dropping redirect, which does not reach Retromod's own classes.
    static void registerHudDraw(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!ForgeHostMembers.lacksMethod(HUD, "extractRenderState", OLD_HUD_DRAW, FIRST_HOST, host)) return;
        t.registerHostCodeAdapter(HUD_ADAPTER, LegacyForge264Bridge::dropHudTracker);
    }

    /** The class with each old HUD draw call taking 26.4's extractor-only form, or the same array when it has none. */
    static byte[] dropHudTracker(byte[] classBytes) {
        if (classBytes == null || !new String(classBytes, StandardCharsets.ISO_8859_1).contains(OLD_HUD_DRAW)) return classBytes;
        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        boolean changed = false;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions.toArray()) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(HUD) && call.name.equals("extractRenderState")
                        && call.desc.equals(OLD_HUD_DRAW)) {
                    // The tracker is the last value pushed, so dropping it leaves the frames as they were.
                    method.instructions.insertBefore(call, new InsnNode(Opcodes.POP));
                    call.desc = "(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V";
                    changed = true;
                }
            }
        }
        if (!changed) return classBytes;
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }
}
