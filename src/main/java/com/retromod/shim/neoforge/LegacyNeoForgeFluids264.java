/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.neoforge;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.RebuiltApiClasses;
import com.retromod.util.McReflect;
import org.objectweb.asm.tree.ClassNode;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Rebuilds NeoForge 26.3's fluid types and flowing fluids on NeoForge 26.4, which keeps a fluid's settings on the fluid. */
public final class LegacyNeoForgeFluids264 {

    static final String NEO = "net/neoforged/neoforge/";
    static final String FORGE = "net/minecraftforge/";
    static final String ROOT = RebuiltApiClasses.ROOT + "neoforge/fluids/";
    static final String TYPE = ROOT + "LegacyFluidType";
    static final String TYPES = ROOT + "LegacyFluidTypes";
    static final String FLOWING = ROOT + "LegacyFlowingFluid";
    static final String CLIENT = ROOT + "LegacyFluidClientExtensions";
    // Every NeoForge host ships this class, so reading it tells a running NeoForge host from an offline run.
    static final String ANCHOR = NEO + "common/NeoForge";
    static final String OLD_TYPE_CLASS = NEO + "fluids/FluidType";
    static final String NEW_SETTINGS = NEO + "fluids/ExtendedFluidProperties";
    static final String ENTITY_EXTENSION = NEO + "common/extensions/IEntityExtension";
    /** The first NeoForge host without fluid types. */
    public static final String FIRST_HOST = "26.4";

    private static final String FLUID = "net/minecraft/world/level/material/Fluid";
    private static final String L_FLUID = "L" + FLUID + ";";
    private static final String L_TYPE = "L" + TYPE + ";";
    private static final String L_KEY = "Lnet/minecraft/resources/ResourceKey;";
    private static final String L_REGISTRY = "Lnet/minecraft/core/Registry;";
    private static final String L_HOLDER = "Lnet/minecraft/core/Holder;";
    private static final String ENTITY = "net/minecraft/world/entity/Entity";
    private static final String L_ENTITY = "L" + ENTITY + ";";
    private static final String L_DEFERRED_HOLDER = "Lnet/neoforged/neoforge/registries/DeferredHolder;";
    private static final String L_SOUND_ACTION = "L" + NEO + "common/SoundAction;";
    private static final String STATE = "net/minecraft/world/level/material/FluidState";
    private static final String BLOCK_STATE = "Lnet/minecraft/world/level/block/state/BlockState;";
    private static final String INTERACTIONS = "fluids/FluidInteractionRegistry";
    private static final String INFO = INTERACTIONS + "$InteractionInformation";

    private LegacyNeoForgeFluids264() {}

    /** The NeoForge 26.4 shim calls this. */
    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!McReflect.isNeoForge() || !hostTakesBridge(host)) return;
        for (String rebuilt : List.of(TYPES, FLOWING, FLOWING + "$Source", FLOWING + "$Flowing", CLIENT)) {
            RebuiltApiClasses.registerTree(t, rebuilt);
        }
        registerClasses(t);
        registerConstants(t);
        registerRegisters(t);
        registerTypeReads(t);
        registerClientCalls(t);
        registerInteractions(t);
        // A 26.3 flowing subclass's source and level overrides would undo 26.4's single fluid.
        t.enablePostProcess(LegacyFlowingFluidAdapter.FLAG);
        if (hostHasFluidHooks(host)) {
            registerEntityHooks(t);
            t.enablePostProcess(LegacyFluidHookAdapter.FLAG);
        }
    }

    /** Whether the host has 26.4's fluid settings and no fluid type; offline or on an unreadable host, by version. */
    static boolean hostTakesBridge(Function<String, ClassNode> host) {
        if (host.apply(ANCHOR) == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, FIRST_HOST) >= 0;
        return host.apply(OLD_TYPE_CLASS) == null && host.apply(NEW_SETTINGS) != null;
    }

    /** Whether the host's entities answer fluid questions per fluid, as NeoForge 26.4's do; unreadable, by version. */
    static boolean hostHasFluidHooks(Function<String, ClassNode> host) {
        ClassNode extension = host.apply(ENTITY_EXTENSION);
        if (extension == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, FIRST_HOST) >= 0;
        return declares(extension, "isInFluidMatching", "(L" + NEO + "fluids/InFluidPredicate;)Z")
                && declares(extension, "isPushedByFluid", "(" + L_FLUID + ")Z")
                && declares(extension, "getFluidMotionScale", "(" + L_FLUID + ")D")
                && declares(extension, "dismountsUnderFluid", "(" + L_HOLDER + L_ENTITY + ")Z");
    }

    private static boolean declares(ClassNode owner, String name, String desc) {
        return owner.methods.stream().anyMatch(method -> method.name.equals(name) && method.desc.equals(desc));
    }

    // Both loaders' names of the removed classes resolve to the stand-ins. NeoForge 26.4 kept the name BaseFlowingFluid
    // for its new fluid, so only a mod known to be older takes that one.
    private static void registerClasses(RetromodTransformer t) {
        for (String root : List.of(NEO, FORGE)) {
            t.registerClassRedirect(root + "fluids/FluidType", TYPE);
            t.registerClassRedirect(root + "fluids/FluidType$Properties", TYPE + "$Properties");
            t.registerClassRedirect(root + "fluids/FluidType$DripstoneDripInfo", TYPE + "$DripstoneDripInfo");
        }
        for (String old : List.of(NEO + "fluids/BaseFlowingFluid", FORGE + "fluids/ForgeFlowingFluid")) {
            t.registerClassRedirect(old, FLOWING);
            for (String nested : List.of("$Properties", "$Source", "$Flowing")) {
                t.registerClassRedirect(old + nested, FLOWING + nested);
            }
        }
        t.limitClassRedirectToKnownModsBefore(NEO + "fluids/BaseFlowingFluid", FIRST_HOST);
    }

    // Removed constants become getters on the rebuilt lookups.
    private static void registerConstants(RetromodTransformer t) {
        String key = "()" + L_KEY;
        t.registerFieldRedirect(NEO + "registries/NeoForgeRegistries$Keys", "FLUID_TYPES", L_KEY, TYPES, "fluidTypeKey", key);
        t.registerFieldRedirect(FORGE + "registries/ForgeRegistries$Keys", "FLUID_TYPES", L_KEY, TYPES, "fluidTypeKey", key);
        t.registerFieldRedirect(NEO + "registries/NeoForgeRegistries", "FLUID_TYPES", L_REGISTRY, TYPES, "fluidTypeRegistry",
                "()" + L_REGISTRY);
        for (String[] type : new String[][] {{"WATER_TYPE", "waterType"}, {"LAVA_TYPE", "lavaType"}, {"EMPTY_TYPE", "emptyType"}}) {
            t.registerFieldRedirect(NEO + "common/NeoForgeMod", type[0], L_HOLDER, TYPES, type[1], "()" + L_DEFERRED_HOLDER);
            t.registerFieldRedirect(FORGE + "common/ForgeMod", type[0], "L" + FORGE + "registries/RegistryObject;", TYPES, type[1],
                    "()" + L_DEFERRED_HOLDER);
        }
        // The fill sound became the fluid's pickup sound, and its action is rebuilt under its old name.
        t.registerFieldRedirect(NEO + "common/SoundActions", "BUCKET_FILL", L_SOUND_ACTION, TYPES, "bucketFill", "()" + L_SOUND_ACTION);
        t.registerFieldRedirect(FORGE + "common/SoundActions", "BUCKET_FILL", "L" + FORGE + "common/SoundAction;", TYPES, "bucketFill",
                "()" + L_SOUND_ACTION);
    }

    // A register for the old fluid type key builds its types on first use, since 26.4 fills fluids before any mod registry.
    private static void registerRegisters(RetromodTransformer t) {
        for (String owner : List.of(NEO + "registries/DeferredRegister", FORGE + "registries/DeferredRegister")) {
            String register = "L" + owner + ";";
            String neoRegister = "Lnet/neoforged/neoforge/registries/DeferredRegister;";
            t.registerMethodRedirect(owner, "create", "(" + L_KEY + "Ljava/lang/String;)" + register, TYPES, "create",
                    "(" + L_KEY + "Ljava/lang/String;)" + neoRegister);
            t.registerMethodRedirect(owner, "create", "(" + L_REGISTRY + "Ljava/lang/String;)" + register, TYPES, "create",
                    "(" + L_REGISTRY + "Ljava/lang/String;)" + neoRegister);
        }
    }

    // A fluid, fluid state or fluid stack's type is the old fluid's own, or one read from a host fluid's settings.
    private static void registerTypeReads(RetromodTransformer t) {
        for (String oldType : List.of(NEO + "fluids/FluidType", FORGE + "fluids/FluidType")) {
            String getter = "()L" + oldType + ";";
            t.registerInheritedMethodRedirect(FLUID, "getFluidType", getter, TYPES, "forFluid", "(" + L_FLUID + ")" + L_TYPE);
            for (String owner : List.of(FLUID, "net/minecraft/world/level/material/FlowingFluid",
                    "net/minecraft/world/level/material/WaterFluid", "net/minecraft/world/level/material/LavaFluid",
                    "net/minecraft/world/level/material/EmptyFluid", NEO + "fluids/BaseFlowingFluid")) {
                t.registerMethodRedirect(owner, "getFluidType", getter, TYPES, "forFluid", "(" + L_FLUID + ")" + L_TYPE, true);
            }
            t.registerMethodRedirect(STATE, "getFluidType", getter, TYPES, "forState", "(L" + STATE + ";)" + L_TYPE, true);
        }
        registerEntityReads(t);
        for (String root : List.of(NEO, FORGE)) {
            t.registerMethodRedirect(root + "fluids/FluidStack", "getFluidType", "()L" + root + "fluids/FluidType;", TYPES, "forStack",
                    "(L" + NEO + "fluids/FluidStack;)" + L_TYPE, true);
        }
    }

    // An entity's fluid type queries become 26.4's per-fluid ones over the type's fluids, or the type's own answer.
    private static void registerEntityReads(RetromodTransformer t) {
        String entity = "net/minecraft/world/entity/Entity";
        String living = "net/minecraft/world/entity/LivingEntity";
        for (String oldType : List.of("L" + NEO + "fluids/FluidType;", "L" + FORGE + "fluids/FluidType;")) {
            String[][] reads = {
                {entity, "canSwimInFluidType", "(" + oldType + ")Z", "(L" + entity + ";" + L_TYPE + ")Z"},
                {entity, "isEyeInFluidType", "(" + oldType + ")Z", "(L" + entity + ";" + L_TYPE + ")Z"},
                {entity, "getFluidTypeHeight", "(" + oldType + ")D", "(L" + entity + ";" + L_TYPE + ")D"},
                {entity, "getFluidMotionScale", "(" + oldType + ")D", "(L" + entity + ";" + L_TYPE + ")D"},
                {entity, "getEyeInFluidType", "()" + oldType, "(L" + entity + ";)" + L_TYPE},
                {living, "canDrownInFluidType", "(" + oldType + ")Z", "(L" + living + ";" + L_TYPE + ")Z"},
            };
            for (String[] read : reads) registerEntityCall(t, read[0], read[1], read[2], read[3]);
        }
    }

    // 26.4 dropped the entity's other fluid type calls and asks its overridable ones per fluid.
    private static void registerEntityHooks(RetromodTransformer t) {
        String state = "Lnet/minecraft/world/level/material/FluidState;";
        List<String[]> calls = new ArrayList<>();
        calls.add(new String[] {"isInFluidType", "()Z", "(" + L_ENTITY + ")Z"});
        calls.add(new String[] {"isInFluidType", "(" + state + ")Z", "(" + L_ENTITY + state + ")Z"});
        for (String oldType : List.of("L" + NEO + "fluids/FluidType;", "L" + FORGE + "fluids/FluidType;")) {
            calls.add(new String[] {"isInFluidType", "(" + oldType + ")Z", "(" + L_ENTITY + L_TYPE + ")Z"});
            calls.add(new String[] {"isPushedByFluid", "(" + oldType + ")Z", "(" + L_ENTITY + L_TYPE + ")Z"});
            calls.add(new String[] {"canBeRiddenUnderFluidType", "(" + oldType + L_ENTITY + ")Z", "(" + L_ENTITY + L_TYPE + L_ENTITY + ")Z"});
        }
        for (String[] call : calls) registerEntityCall(t, ENTITY, call[0], call[1], call[2]);
        // A super call in an old override goes to the helper's super form, which LegacyFluidHookAdapter makes a super call of
        // the 26.4 hook, since the helper itself asks the entity and would run the override again.
        t.registerSuperCallHelper(TYPES, "isPushedByFluid", "(" + L_ENTITY + L_TYPE + ")Z", "superIsPushedByFluid");
        t.registerSuperCallHelper(TYPES, "getFluidMotionScale", "(" + L_ENTITY + L_TYPE + ")D", "superGetFluidMotionScale");
        t.registerSuperCallHelper(TYPES, "canBeRiddenUnderFluidType", "(" + L_ENTITY + L_TYPE + L_ENTITY + ")Z",
                "superCanBeRiddenUnderFluidType");
    }

    // A mod entity that declares the method itself keeps its own call; the host's entity classes go to the helper.
    private static void registerEntityCall(RetromodTransformer t, String declaringOwner, String name, String oldDesc, String helperDesc) {
        t.registerInheritedMethodRedirect(declaringOwner, name, oldDesc, TYPES, name, helperDesc);
        for (String owner : List.of(declaringOwner, "net/minecraft/world/entity/LivingEntity", "net/minecraft/world/entity/player/Player",
                "net/minecraft/client/player/LocalPlayer", "net/minecraft/world/entity/animal/Animal")) {
            t.registerMethodRedirect(owner, name, oldDesc, TYPES, name, helperDesc, true);
        }
    }

    // Client extensions go to each fluid of a type; a mod's call names the old or the new extension interface.
    private static void registerClientCalls(RetromodTransformer t) {
        String event = NEO + "client/extensions/common/RegisterClientExtensionsEvent";
        String extensions = NEO + "client/extensions/common/IClientFluidExtensions";
        String helperExtensions = "L" + event + ";L" + extensions + ";";
        // NeoForge's old name already resolves to the new interface; Forge's did through NeoForge's, which 26.4 removed.
        String forgeExtensions = FORGE + "client/extensions/common/IClientFluidTypeExtensions";
        t.registerClassRedirect(forgeExtensions, extensions);
        for (String ext : List.of(NEO + "client/extensions/common/IClientFluidTypeExtensions", forgeExtensions, extensions)) {
            String lExt = "L" + ext + ";";
            for (String oldType : List.of("L" + NEO + "fluids/FluidType;", "L" + FORGE + "fluids/FluidType;", L_TYPE)) {
                t.registerMethodRedirect(event, "registerFluidType", "(" + lExt + "[" + oldType + ")V", CLIENT, "registerFluidType",
                        "(" + helperExtensions + "[" + L_TYPE + ")V", true);
                t.registerMethodRedirect(ext, "of", "(" + oldType + ")" + lExt, CLIENT, "of", "(" + L_TYPE + ")L" + extensions + ";");
            }
            t.registerMethodRedirect(event, "registerFluidType", "(" + lExt + "[" + L_HOLDER + ")V", CLIENT, "registerFluidType",
                    "(" + helperExtensions + "[" + L_HOLDER + ")V", true);
        }
        for (String oldType : List.of("L" + NEO + "fluids/FluidType;", L_TYPE)) {
            t.registerMethodRedirect(event, "isFluidTypeRegistered", "(" + oldType + ")Z", CLIENT, "isFluidTypeRegistered",
                    "(L" + event + ";" + L_TYPE + ")Z", true);
        }
    }

    // Interactions were keyed by fluid type and are keyed by fluid on 26.4.
    private static void registerInteractions(RetromodTransformer t) {
        for (String root : List.of(NEO, FORGE)) {
            String info = "L" + root + INFO + ";";
            String neoInfo = "L" + NEO + INFO + ";";
            String oldType = "L" + root + "fluids/FluidType;";
            t.registerMethodRedirect(root + INTERACTIONS, "addInteraction", "(" + oldType + info + ")V", TYPES, "addInteraction",
                    "(" + L_TYPE + neoInfo + ")V");
            t.registerConstructorRedirect(root + INFO, "(" + oldType + BLOCK_STATE + ")V", TYPES, "interaction",
                    "(" + L_TYPE + BLOCK_STATE + ")" + neoInfo);
            t.registerConstructorRedirect(root + INFO, "(" + oldType + "Ljava/util/function/Function;)V", TYPES, "interaction",
                    "(" + L_TYPE + "Ljava/util/function/Function;)" + neoInfo);
        }
    }
}
