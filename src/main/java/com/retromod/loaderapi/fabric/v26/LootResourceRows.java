/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26;

import com.retromod.core.RedirectKey;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.SyntheticEmbedder;
import com.retromod.loaderapi.LoaderApiRegistration;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec.ConvertedArg;
import com.retromod.loaderapi.fabric.v26.synth.SamBridgeSpec.HostArg;
import com.retromod.shim.fabric.embedded.LegacyResourceConditionSupport;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Registers batches L1 and L2: old loot table events and builders, resource conditions and reload listeners. */
public final class LootResourceRows {

    private static final String API = "net/fabricmc/fabric/api/";
    private static final String LOOT = "com/retromod/loaderapi/fabric/v26/loot/";
    private static final String SHARED = LOOT + "shared/";
    private static final String RESOURCE = "com/retromod/loaderapi/fabric/v26/resource/";
    private static final String BRIDGES = "com/retromod/loaderapi/fabric/v26/synth/";
    private static final String OBJECT = "Ljava/lang/Object;";

    // Minecraft and Fabric API names, after the intermediary remap.
    private static final String RESOURCE_MANAGER = "Lnet/minecraft/server/packs/resources/ResourceManager;";
    private static final String IDENTIFIER = "Lnet/minecraft/resources/Identifier;";
    private static final String KEY = "Lnet/minecraft/resources/ResourceKey;";
    private static final String TABLE = "Lnet/minecraft/world/level/storage/loot/LootTable;";
    private static final String TABLE_BUILDER = "Lnet/minecraft/world/level/storage/loot/LootTable$Builder;";
    private static final String REGISTRY = "Lnet/minecraft/core/Registry;";
    private static final String EXECUTOR = "Ljava/util/concurrent/Executor;";
    private static final String FUTURE = "Ljava/util/concurrent/CompletableFuture;";
    private static final String PROFILER = "Lnet/minecraft/util/profiling/ProfilerFiller;";

    // 1.20.5 removed LootDataManager; the callbacks before it still name it, so it points at the rebuilt stand-in.
    static final String LOOT_DATA_MANAGER = "net/minecraft/world/level/storage/loot/LootDataManager";
    static final String LEGACY_LOOT_DATA = "com/retromod/legacyapi/minecraft/world/level/storage/loot/LegacyLootData";
    private static final String OLD_SOURCE = API + "loot/v2/LootTableSource";
    private static final String HOST_SOURCE = API + "loot/v3/LootTableSource";
    private static final String OLD_SUPPLIER = API + "loot/v1/FabricLootSupplierBuilder";
    private static final String OLD_SETTER = API + "loot/v1/event/LootTableLoadingCallback$LootTableSetter";
    private static final String SHARED_SETTER = SHARED + "LegacyLootTableSetter";

    /** The class moves an old callback descriptor passes through before it reaches the redirects. */
    private static final Map<String, String> CALLBACK_MOVES = Map.of(
            LOOT_DATA_MANAGER, LEGACY_LOOT_DATA,
            OLD_SOURCE, HOST_SOURCE,
            OLD_SUPPLIER, "net/minecraft/world/level/storage/loot/LootTable$Builder",
            OLD_SETTER, SHARED_SETTER);

    /** One shape of an old callback method and the shared type's erased method that serves it. */
    record Shape(String typedDesc, String erasedName, String erasedDesc) {}

    /** An old callback type, the shared type every mod names instead, and the shapes it had. */
    record Callback(String oldName, String sharedName, String sam, List<Shape> shapes) {}

    private static final String MANAGER = "L" + LOOT_DATA_MANAGER + ";";
    private static final String SOURCE = "L" + OLD_SOURCE + ";";

    /** The old v1 and v2 loot callbacks, in their raw descriptors; {@link #CALLBACK_MOVES} gives the moved ones. */
    static final List<Callback> LOOT_CALLBACKS = List.of(
            new Callback(API + "loot/v2/LootTableEvents$Modify", SHARED + "LegacyLootModify", "modifyLootTable", List.of(
                    new Shape("(" + KEY + TABLE_BUILDER + SOURCE + ")V", "modifyLegacyLootTable",
                            "(" + OBJECT.repeat(3) + ")V"),
                    new Shape("(" + RESOURCE_MANAGER + MANAGER + IDENTIFIER + TABLE_BUILDER + SOURCE + ")V",
                            "modifyLegacyLootTableById", "(" + OBJECT.repeat(5) + ")V"))),
            new Callback(API + "loot/v2/LootTableEvents$Replace", SHARED + "LegacyLootReplace", "replaceLootTable", List.of(
                    new Shape("(" + KEY + TABLE + SOURCE + ")" + TABLE, "replaceLegacyLootTable",
                            "(" + OBJECT.repeat(3) + ")" + OBJECT),
                    new Shape("(" + RESOURCE_MANAGER + MANAGER + IDENTIFIER + TABLE + SOURCE + ")" + TABLE,
                            "replaceLegacyLootTableById", "(" + OBJECT.repeat(5) + ")" + OBJECT))),
            new Callback(API + "loot/v2/LootTableEvents$Loaded", SHARED + "LegacyLootLoaded", "onLootTablesLoaded", List.of(
                    new Shape("(" + RESOURCE_MANAGER + REGISTRY + ")V", "onLegacyLootTablesLoaded",
                            "(" + OBJECT.repeat(2) + ")V"),
                    new Shape("(" + RESOURCE_MANAGER + MANAGER + ")V", "onLegacyLootTablesLoadedWithManager",
                            "(" + OBJECT.repeat(2) + ")V"))),
            new Callback(API + "loot/v1/event/LootTableLoadingCallback", SHARED + "LegacyLootTableLoadingCallback",
                    "onLootTableLoading", List.of(
                    new Shape("(" + RESOURCE_MANAGER + MANAGER + IDENTIFIER + "L" + OLD_SUPPLIER + ";L" + OLD_SETTER + ";)V",
                            "onLegacyLootTableLoading", "(" + OBJECT.repeat(5) + ")V"))),
            new Callback(OLD_SETTER, SHARED_SETTER, "set", List.of(
                    new Shape("(" + TABLE + ")V", "setLegacyLootTable", "(" + OBJECT + ")V"))));

    /** The old v2 events class; its three fields keep their names on the shared holder. */
    static final String OLD_LOOT_EVENTS = API + "loot/v2/LootTableEvents";
    static final String SHARED_LOOT_EVENTS = SHARED + "LegacyLootTableEvents";

    // 1.20.5 to 1.21.1 conditions test with a holder lookup; 26.1 to 26.3 pass a registry info lookup, 26.4 a holder
    // getter provider. FabricLegacyRegistrationApiShim gives an old condition class the host's test.
    static final String CONDITION = API + "resource/conditions/v1/ResourceCondition";
    static final String OLD_TEST = "(Lnet/minecraft/core/HolderLookup$Provider;)Z";
    static final String CONDITION_LOOKUPS = RESOURCE + "LegacyConditionLookups";
    static final String CONDITION_SUPPORT = "com/retromod/shim/fabric/embedded/LegacyResourceConditionSupport";

    // Before 1.21.2 a simple reload listener took a profiler in load and apply; 26.x takes none.
    static final String RELOAD_LISTENER = API + "resource/SimpleResourceReloadListener";
    static final String OLD_LOAD = "(" + RESOURCE_MANAGER + PROFILER + EXECUTOR + ")" + FUTURE;
    static final String HOST_LOAD = "(" + RESOURCE_MANAGER + EXECUTOR + ")" + FUTURE;
    static final String OLD_APPLY = "(" + OBJECT + RESOURCE_MANAGER + PROFILER + EXECUTOR + ")" + FUTURE;
    static final String HOST_APPLY = "(" + OBJECT + RESOURCE_MANAGER + EXECUTOR + ")" + FUTURE;
    static final String LOAD_BRIDGE = BRIDGES + "LegacyReloadListenerLoadBridge";
    static final String RELOAD_BRIDGE = BRIDGES + "LegacyReloadListenerBridge";
    static final String RELOAD_KEYS = RESOURCE + "LegacyReloadKeys";

    /** Compiled helpers that redirected calls land on. */
    public static final List<String> HELPERS = List.of(LOOT + "LegacyLootBuilders", RELOAD_KEYS, CONDITION_LOOKUPS);

    private LootResourceRows() {}

    /** Registers the shared loot types, the condition test calls, the reload listener bridges and the helper owners. */
    public static void register(LoaderApiRegistration registration) {
        RetromodTransformer transformer = registration.transformer();
        for (String helper : HELPERS) {
            registration.claim(RedirectKey.type(helper));
            transformer.registerClassOwner(helper);
        }
        registration.redirectClass(LOOT_DATA_MANAGER, LEGACY_LOOT_DATA);
        FabricApi26Rows.shipRebuilt(registration, LEGACY_LOOT_DATA);
        // The shared holder is claimed as the shared callback types are, since every old field read lands on it.
        registration.claim(RedirectKey.type(SHARED_LOOT_EVENTS));
        registration.redirectClass(OLD_LOOT_EVENTS, SHARED_LOOT_EVENTS);
        registerLootCallbacks(registration);
        // A mod that tests a condition itself passes a holder lookup, which the helper adapts to the host's.
        registration.redirectMethod(CONDITION, "test", OLD_TEST, CONDITION_LOOKUPS, "test",
                "(" + OBJECT + OBJECT + ")Z", true);
        registerReloadListener(registration);
        // Only the coverage report reads this key: the remap already renames method_25931 to reload in a mod's
        // call, and the class move then reaches SimpleReloadListener, so no translated mod changes.
        String reload = "(Lnet/minecraft/server/packs/resources/PreparableReloadListener$SharedState;" + EXECUTOR
                + "Lnet/minecraft/server/packs/resources/PreparableReloadListener$PreparationBarrier;" + EXECUTOR + ")" + FUTURE;
        String reloader = API + "resource/v1/reloader/SimpleReloadListener";
        registration.redirectMethod(reloader, "method_25931", reload, reloader, "reload", reload, false);
        // The pre-1.20.5 predicate condition becomes a typed host condition, through the class the older bridge embeds.
        registration.claim(RedirectKey.type(CONDITION_SUPPORT));
        SyntheticEmbedder.registerClassResource(transformer, CONDITION_SUPPORT, LegacyResourceConditionSupport.class);
    }

    /** Points every old loot callback, its lambdas and its typed calls at the shared type. */
    private static void registerLootCallbacks(LoaderApiRegistration registration) {
        RetromodTransformer transformer = registration.transformer();
        // Every claim comes first: a type claim clears all registrations keyed on the type.
        for (Callback callback : LOOT_CALLBACKS) {
            registration.claim(RedirectKey.type(callback.oldName()));
            registration.claim(RedirectKey.type(callback.sharedName()));
        }
        for (Callback callback : LOOT_CALLBACKS) {
            for (String name : List.of(callback.oldName(), callback.sharedName())) {
                for (Shape shape : callback.shapes()) {
                    for (String desc : spellings(shape.typedDesc())) {
                        registration.claim(RedirectKey.method(name, callback.sam(), desc));
                    }
                }
            }
        }
        for (Callback callback : LOOT_CALLBACKS) {
            transformer.registerClassRedirect(callback.oldName(), callback.sharedName());
            for (String name : List.of(callback.oldName(), callback.sharedName())) {
                for (Shape shape : callback.shapes()) {
                    // A lambda is built on its shape's erased method, and the shared type finds a class's own
                    // typed method when it runs. The method type may be read before or after the class moves.
                    for (String desc : spellings(shape.typedDesc())) {
                        transformer.registerInheritedMethodRedirect(name, callback.sam(), desc, callback.sharedName(),
                                shape.erasedName(), shape.erasedDesc());
                        transformer.registerLambdaSamRetype(name, callback.sam(), desc, shape.erasedName(),
                                shape.erasedDesc());
                    }
                }
            }
        }
    }

    /** {@code desc} as a mod wrote it and as it reads once the callback's class moves ran. */
    static Set<String> spellings(String desc) {
        Set<String> spellings = new LinkedHashSet<>();
        spellings.add(desc);
        String moved = desc;
        for (Map.Entry<String, String> move : CALLBACK_MOVES.entrySet()) {
            moved = moved.replace("L" + move.getKey() + ";", "L" + move.getValue() + ";");
        }
        spellings.add(moved);
        return spellings;
    }

    /** Gives a reload listener class from before 1.21.2 the host's profiler-free {@code load} and {@code apply}. */
    private static void registerReloadListener(LoaderApiRegistration registration) {
        // Two chained per-mod bridges call the class's old methods with the inactive profiler.
        String profiler = "profiler";
        String profilerDesc = "(" + OBJECT + ")" + OBJECT;
        SamBridgeSpec load = new SamBridgeSpec(LOAD_BRIDGE, List.of(RELOAD_LISTENER), "load", OLD_LOAD, "load",
                HOST_LOAD, List.of(new HostArg(0), new ConvertedArg(0, RELOAD_KEYS, profiler, profilerDesc, false),
                        new HostArg(1)), SamBridgeSpec.Result.SAME);
        SamBridgeSpec apply = new SamBridgeSpec(RELOAD_BRIDGE, List.of(LOAD_BRIDGE), "apply", OLD_APPLY, "apply",
                HOST_APPLY, List.of(new HostArg(0), new HostArg(1),
                        new ConvertedArg(1, RELOAD_KEYS, profiler, profilerDesc, false), new HostArg(2)),
                SamBridgeSpec.Result.SAME);
        registration.registerPerModSynthetic(LOAD_BRIDGE, load.generate());
        registration.registerPerModSynthetic(RELOAD_BRIDGE, apply.generate());
        registration.replaceImplementedInterfaceForModsBefore(RELOAD_LISTENER, RELOAD_BRIDGE, "1.21.2");
        // A call to the old methods reaches the class's own through the bridge, which declares them.
        registration.redirectMethod(RELOAD_LISTENER, "load", OLD_LOAD, RELOAD_BRIDGE, "load", OLD_LOAD, false);
        registration.redirectMethod(RELOAD_LISTENER, "apply", OLD_APPLY, RELOAD_BRIDGE, "apply", OLD_APPLY, false);
    }
}
