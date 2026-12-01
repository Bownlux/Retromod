/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.tree.ClassNode;

import java.util.List;
import java.util.function.Function;

/** The 26.x gameplay, level, file and client call bridges on NeoForge and Forge hosts from 1.20.5 to 1.21.11, each where it links there. */
public final class LegacyCarriedCallsOlderHosts {

    static final String ITEM_CALLS = LegacyGameplayCallsBridge.ITEM_CALLS;
    static final String CHAT_CALLS = LegacyGameplayCallsBridge.CHAT_CALLS;
    static final String LEVEL_CALLS = LegacyGameplayCallsBridge.LEVEL_CALLS;
    static final String SERVER_CALLS = LegacyGameplayCallsBridge.SERVER_CALLS;
    static final String NETWORK_CALLS = LegacyGameplayCallsBridge.NETWORK_CALLS;
    static final String REGISTRY_TAGS = LegacyGameplayCallsBridge.REGISTRY_TAGS;
    static final String NBT_FILES = Legacy1201MemberBridge.NBT_FILES;
    static final String STRUCTURE_SETTINGS = Legacy1201MemberBridge.STRUCTURE_SETTINGS;
    static final String IDENTIFIER_CHECKS = Legacy1201MemberBridge.IDENTIFIER_CHECKS;
    static final String CLIENT_MEMBERS = Legacy1201MemberBridge.CLIENT_MEMBERS;
    static final String ERA_WORLD = LegacyEraCallsBridge.WORLD;
    static final String ERA_CLIENT = LegacyEraCallsBridge.CLIENT;
    static final String LEVEL_EVENTS = Legacy1201MemberBridge.LEVEL_EVENTS;
    static final String OLDER_CLIENT = RebuiltApiClasses.ROOT + "minecraft/client/LegacyOlderClientCalls";
    /** The key mapping checks before 1.21.9, answered by reflection on any host that has key categories. */
    static final String KEYS = "com/retromod/polyfill/minecraft/RetroKeyMapping";
    /** Every helper this pass may send a call to. */
    static final List<String> ROOTS = List.of(ITEM_CALLS, CHAT_CALLS, LEVEL_CALLS, SERVER_CALLS, NETWORK_CALLS, REGISTRY_TAGS,
            NBT_FILES, STRUCTURE_SETTINGS, IDENTIFIER_CHECKS, CLIENT_MEMBERS, ERA_WORLD, ERA_CLIENT, LEVEL_EVENTS, OLDER_CLIENT);

    static final String L_POS = "Lnet/minecraft/core/BlockPos;";
    static final String L_TAG = "Lnet/minecraft/nbt/CompoundTag;";
    static final String PLACE_SETTINGS = "net/minecraft/world/level/levelgen/structure/templatesystem/StructurePlaceSettings";

    /** The cut-down helpers of one host, kept across the several shims of one registration pass. */
    private record Helpers(Function<String, ClassNode> host, RebuiltHostLinks.Pruned pruned) {}

    private static volatile Helpers cached;

    private LegacyCarriedCallsOlderHosts() {}

    /** Registers each call the host lacks whose 26.x helper links there; 26.1 and newer take the 26.x bridges themselves. */
    public static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        if (!targetAtLeast("1.20.5") || targetAtLeast("26.1")) return;
        if (host.apply("net/minecraft/world/entity/Entity") == null) return;
        RebuiltHostLinks.Pruned helpers = helpers(t, host);
        LegacyVanillaGapsOlderHosts.Members m = new LegacyVanillaGapsOlderHosts.Members(t, host, helpers);
        registerItemsAndChat(m);
        registerLevel(m);
        registerFiles(m);
        registerClient(m);
        helpers.register(t);
    }

    /** Advancement displays, block item states, colors, chat types, attribute operations and registry getters in their old shapes. */
    static void registerItemsAndChat(LegacyVanillaGapsOlderHosts.Members m) {
        String advancement = "net/minecraft/advancements/Advancement";
        m.receiver(advancement, "getDisplay", "()Lnet/minecraft/advancements/DisplayInfo;", "1.21.1", ITEM_CALLS);
        String state = "Lnet/minecraft/world/level/block/state/BlockState;";
        m.statik("net/minecraft/world/item/BlockItem", "updateState",
                "(" + state + "Lnet/minecraft/world/level/block/state/properties/Property;Ljava/lang/String;)" + state, "1.21.1", ITEM_CALLS);
        m.statik("net/minecraft/network/chat/TextColor", "parseColor", "(Ljava/lang/String;)Lnet/minecraft/network/chat/TextColor;",
                "1.21.1", CHAT_CALLS);
        m.receiver("net/minecraft/network/chat/ChatType$Bound", "chatType", "()Lnet/minecraft/network/chat/ChatType;", "1.21.1",
                CHAT_CALLS);
        m.rename("net/minecraft/world/entity/ai/attributes/AttributeModifier$Operation", "toValue", "()I", "id", "1.21.1");
        // 1.20.2 moved the var int size onto VarInt, with the same meaning.
        String buf = "net/minecraft/network/FriendlyByteBuf";
        if (m.lacks(buf, "getVarIntSize", "(I)I") && m.has("net/minecraft/network/VarInt", "getByteSize", "(I)I")) {
            m.t().registerMethodRedirect(buf, "getVarIntSize", "(I)I", "net/minecraft/network/VarInt", "getByteSize", "(I)I");
            m.t().limitRedirectToModsBefore(buf, "getVarIntSize", "(I)I", "1.21.1");
        }
        // 1.21.2 renamed the registry's holder, tag and stream getters to their lookup names; 26.x registers the same renames.
        String key = "(Lnet/minecraft/resources/ResourceKey;)Ljava/util/Optional;";
        String[][] holderRenames = {{"getHolder", key, "get"}, {"getHolder", "(L" + m.idClass() + ";)Ljava/util/Optional;", "get"},
                {"getHolder", "(I)Ljava/util/Optional;", "get"}, {"getTag", "(Lnet/minecraft/tags/TagKey;)Ljava/util/Optional;", "get"},
                {"holders", "()Ljava/util/stream/Stream;", "listElements"}};
        for (String owner : List.of("net/minecraft/core/Registry", "net/minecraft/core/DefaultedRegistry")) {
            for (String[] rename : holderRenames) m.rename(owner, rename[0], rename[1], rename[2], "1.21.2");
        }
        // 1.21.2 folded the registry's tag getter into its lookup; a mod may name the defaulted registry.
        String tag = "(Lnet/minecraft/tags/TagKey;)Lnet/minecraft/core/HolderSet$Named;";
        String registry = "net/minecraft/core/Registry";
        for (String owner : List.of(registry, "net/minecraft/core/DefaultedRegistry")) {
            if (m.lacks(registry, "getOrCreateTag", tag)) {
                m.redirect(owner, "getOrCreateTag", tag, "(L" + registry + ";" + tag.substring(1), "1.21.2", false, REGISTRY_TAGS);
            }
        }
    }

    /** Structure lookups, state pathfinding, spawner entries, skulls, portals and spawn packets. */
    static void registerLevel(LegacyVanillaGapsOlderHosts.Members m) {
        String structures = "net/minecraft/world/level/StructureManager";
        String pieceAt = "(" + L_POS + "Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/world/level/levelgen/structure/StructureStart;";
        m.receiver(structures, "getStructureWithPieceAt", pieceAt, "1.21.1", LEVEL_CALLS);
        // The helper takes the state as Object, so a call made through BlockStateBase passes the verifier too.
        String pathfindable = "(Lnet/minecraft/world/level/BlockGetter;" + L_POS + "Lnet/minecraft/world/level/pathfinder/PathComputationType;)Z";
        for (String owner : List.of("net/minecraft/world/level/block/state/BlockState",
                "net/minecraft/world/level/block/state/BlockBehaviour$BlockStateBase")) {
            m.redirect(owner, "isPathfindable", pathfindable, "(Ljava/lang/Object;" + pathfindable.substring(1), "1.21.1", false, LEVEL_CALLS);
        }
        m.receiver("net/minecraft/world/level/block/entity/SkullBlockEntity", "getOwnerProfile", "()Lcom/mojang/authlib/GameProfile;",
                "1.21.1", LEVEL_CALLS);
        m.receiver("net/minecraft/world/level/portal/PortalForcer", "findPortalAround",
                "(" + L_POS + "ZLnet/minecraft/world/level/border/WorldBorder;)Ljava/util/Optional;", "1.21", ERA_WORLD);
        // Level events with a player source, and game events from before they were holders; mods call them on any level type.
        String accessor = "net/minecraft/world/level/LevelAccessor";
        String gameEvent = "Lnet/minecraft/world/level/gameevent/GameEvent;";
        String[][] events = {{"levelEvent", "(Lnet/minecraft/world/entity/player/Player;I" + L_POS + "I)V"},
                {"gameEvent", "(Lnet/minecraft/world/entity/Entity;" + gameEvent + L_POS + ")V"},
                {"gameEvent", "(" + gameEvent + L_POS + "Lnet/minecraft/world/level/gameevent/GameEvent$Context;)V"}};
        for (String[] event : events) {
            String helperDesc = "(L" + accessor + ";" + event[1].substring(1);
            if (!m.lacks(accessor, event[0], event[1]) || !m.keeps(LEVEL_EVENTS, event[0], helperDesc)) continue;
            for (String owner : Legacy1201MemberBridge.LEVEL_OWNERS) {
                if (m.host().apply(owner) != null) m.t().registerMethodRedirect(owner, event[0], event[1], LEVEL_EVENTS, event[0], helperDesc, true);
            }
            m.t().registerInheritedMethodRedirect(accessor, event[0], event[1], LEVEL_EVENTS, event[0], helperDesc);
        }
        // 1.20.5 gave a spawner entry its equipment, and a spawn packet is built from the server's tracker now.
        String spawnData = "net/minecraft/world/level/SpawnData";
        String oldSpawnData = "(" + L_TAG + "Ljava/util/Optional;)V";
        factory(m, spawnData, oldSpawnData, LEVEL_CALLS, "spawnData", "1.21.1");
        String addEntity = "net/minecraft/network/protocol/game/ClientboundAddEntityPacket";
        for (String form : List.of("(Lnet/minecraft/world/entity/Entity;)V", "(Lnet/minecraft/world/entity/Entity;I)V")) {
            factory(m, addEntity, form, NETWORK_CALLS, "addEntity", "1.21.1");
        }
        // 1.20.5 split chunk generation into GenerationChunkHolder, which names the same status and future differently.
        String holder = "net/minecraft/server/level/ChunkHolder";
        String status = "()Lnet/minecraft/world/level/chunk/status/ChunkStatus;";
        m.rename(holder, "getLastAvailableStatus", status, "getLatestStatus", "1.21.1");
        String schedule = "(Lnet/minecraft/world/level/chunk/status/ChunkStatus;Lnet/minecraft/server/level/ChunkMap;)"
                + "Ljava/util/concurrent/CompletableFuture;";
        m.redirect(holder, "getOrScheduleFuture", schedule, "(Lnet/minecraft/server/level/GenerationChunkHolder;" + schedule.substring(1),
                "1.21.1", false, SERVER_CALLS);
    }

    /** NBT file reads and writes, liquid placement, and the id check, which 1.20.3 and 1.20.5 replaced. */
    static void registerFiles(LegacyVanillaGapsOlderHosts.Members m) {
        String nbtIo = "net/minecraft/nbt/NbtIo";
        String[][] files = {{"read", "(Ljava/io/File;)" + L_TAG}, {"write", "(" + L_TAG + "Ljava/io/File;)V"},
                {"readCompressed", "(Ljava/io/File;)" + L_TAG}, {"readCompressed", "(Ljava/io/InputStream;)" + L_TAG},
                {"writeCompressed", "(" + L_TAG + "Ljava/io/File;)V"}};
        for (String[] file : files) m.statik(nbtIo, file[0], file[1], "1.20.3", NBT_FILES);
        m.receiver(PLACE_SETTINGS, "setKeepLiquids", "(Z)L" + PLACE_SETTINGS + ";", "1.20.5", STRUCTURE_SETTINGS);
        m.statik(m.idClass(), "isValidResourceLocation", "(Ljava/lang/String;)Z", "1.20.5", IDENTIFIER_CHECKS);
    }

    /** Skins, the profiler, the event loop's queue, the screen background, key mapping checks and selection list bounds. */
    static void registerClient(LegacyVanillaGapsOlderHosts.Members m) {
        if (m.host().apply("net/minecraft/client/Minecraft") == null) return;
        String skin = "()L" + m.idClass() + ";";
        m.receiver("net/minecraft/client/multiplayer/PlayerInfo", "getSkinLocation", skin, "1.20.2", ERA_CLIENT);
        String clientPlayer = "net/minecraft/client/player/AbstractClientPlayer";
        for (String owner : LegacyEraCallsBridge.CLIENT_PLAYERS) {
            m.redirect(owner, "getSkinTextureLocation", skin, "(L" + clientPlayer + ";" + skin.substring(1), "1.20.2", false, ERA_CLIENT);
        }
        String minecraft = "net/minecraft/client/Minecraft";
        m.receiver(minecraft, "getProfiler", "()Lnet/minecraft/util/profiling/ProfilerFiller;", "1.21.2", CLIENT_MEMBERS);
        // The event loop's tell became schedule, with the same queued meaning.
        String runnable = "(Ljava/lang/Runnable;)V";
        for (String owner : List.of(minecraft, "net/minecraft/server/MinecraftServer", "net/minecraft/util/thread/BlockableEventLoop",
                "net/minecraft/util/thread/ReentrantBlockableEventLoop")) {
            m.rename(owner, "tell", runnable, "schedule", "1.21");
        }
        // 1.20.2 gave the background the mouse and partial tick, which it no longer reads.
        String screen = "net/minecraft/client/gui/screens/Screen";
        String graphics = "net/minecraft/client/gui/GuiGraphics";
        String background = "(L" + graphics + ";)V";
        if (m.lacks(screen, "renderBackground", background)) {
            m.redirect(screen, "renderBackground", background, "(L" + screen + ";L" + graphics + ";)V", "1.20.2", true, OLDER_CLIENT);
        }
        // 1.21.9 turned the key mapping checks into input events and its category into a record.
        String keyMapping = "net/minecraft/client/KeyMapping";
        if (m.lacks(keyMapping, "getCategory", "()Ljava/lang/String;") && m.host().apply(keyMapping + "$Category") != null) {
            Common_1_21_11_to_26_1_ClassMoves.ensureSyntheticRegistered(m.t(), KEYS);
            m.t().registerMethodRedirect(keyMapping, "matches", "(II)Z", KEYS, "matches", "(Ljava/lang/Object;II)Z");
            m.t().registerMethodRedirect(keyMapping, "matchesMouse", "(I)Z", KEYS, "matchesMouse", "(Ljava/lang/Object;I)Z");
            m.t().registerMethodRedirect(keyMapping, "getCategory", "()Ljava/lang/String;", KEYS, "categoryName",
                    "(Ljava/lang/Object;)Ljava/lang/String;");
        }
        // A list's top is its widget y now; mods read it through their own list class too.
        String selectionList = "net/minecraft/client/gui/components/AbstractSelectionList";
        if (m.lacks(selectionList, "getTop", "()I") && m.has(selectionList, "getY", "()I")) {
            m.t().registerMethodRedirect(selectionList, "getTop", "()I", selectionList, "getY", "()I");
            m.t().registerInheritedMethodRedirect(selectionList, "getTop", "()I", selectionList, "getY", "()I");
        }
        // A list takes its own height and top now, instead of the screen height and its top and bottom.
        for (String list : Legacy1201MemberBridge.SELECTION_LISTS) {
            if (m.lacks(list, "<init>", Legacy1201MemberBridge.OLD_LIST_CTOR) && m.has(list, "<init>", Legacy1201MemberBridge.NEW_LIST_CTOR)) {
                m.t().registerSuperConstructorAdapter(list, Legacy1201MemberBridge.OLD_LIST_CTOR, Legacy1201MemberBridge.NEW_LIST_CTOR,
                        Legacy1201MemberBridge::listBounds);
            }
        }
    }

    private static RebuiltHostLinks.Pruned helpers(RetromodTransformer t, Function<String, ClassNode> host) {
        Helpers now = cached;
        if (now != null && now.host() == host) return now.pruned();
        // The helpers are written for 26.x, so a host before 1.21.11 reads them with its own id class.
        RebuiltHostLinks.Pruned pruned = RebuiltHostLinks.prune(ROOTS, host, RebuiltApiClasses.idNames());
        cached = new Helpers(host, pruned);
        t.onRegistrationReset(() -> cached = null);
        return pruned;
    }

    /** Sends {@code new Owner(args)} to a helper factory that builds the host's form, where the host lacks the old constructor. */
    private static void factory(LegacyVanillaGapsOlderHosts.Members m, String owner, String oldDesc, String helper, String helperName,
            String firstWithout) {
        String helperDesc = oldDesc.substring(0, oldDesc.length() - 1) + "L" + owner + ";";
        if (!m.lacks(owner, "<init>", oldDesc) || !m.keeps(helper, helperName, helperDesc)) return;
        m.t().registerConstructorRedirect(owner, oldDesc, helper, helperName, helperDesc);
        m.t().limitRedirectToModsBefore(owner, "<init>", oldDesc, firstWithout);
    }

    private static boolean targetAtLeast(String version) {
        return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, version) >= 0;
    }
}
