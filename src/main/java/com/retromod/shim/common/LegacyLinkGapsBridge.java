/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.tree.ClassNode;

import java.util.List;
import java.util.function.Function;

/** Single members that kept otherwise clean mods from linking on 1.20.5 to 26.x hosts, each answered where its helper links. */
public final class LegacyLinkGapsBridge {

    static final String WORLD = RebuiltApiClasses.ROOT + "minecraft/world/LegacyWorldLinkGaps";
    static final String CLIENT = RebuiltApiClasses.ROOT + "minecraft/client/LegacyClientLinkGaps";
    static final String LIGHTING_BEFORE_262 = RebuiltApiClasses.ROOT + "minecraft/client/LegacyGuiLightingBefore262";
    static final String RENDER_BOUNDS = RebuiltApiClasses.ROOT + "neoforge/client/LegacyRenderBounds";
    static final String OPTION_ENUM = RebuiltApiClasses.ROOT + "minecraft/util/OptionEnum";
    static final String OPTION_CALLS = RebuiltApiClasses.ROOT + "minecraft/client/LegacyOptionEnums";
    static final String BEDS = RebuiltApiClasses.ROOT + "minecraft/world/LegacyBedLinkGaps";
    static final String SLEEP_PROBLEMS = RebuiltApiClasses.ROOT + "minecraft/world/LegacySleepProblems";
    static final List<String> ROOTS = List.of(WORLD, CLIENT, LIGHTING_BEFORE_262, RENDER_BOUNDS, OPTION_ENUM, OPTION_CALLS, BEDS,
            SLEEP_PROBLEMS);

    static final String ENTITY = "net/minecraft/world/entity/Entity";
    static final String VEC3 = "net/minecraft/world/phys/Vec3";
    static final String AABB = "net/minecraft/world/phys/AABB";
    static final String BIOME = "net/minecraft/world/level/biome/Biome";
    static final String TNT = "net/minecraft/world/level/block/TntBlock";
    static final String DISPLAY = "net/minecraft/world/entity/Display";
    static final String COMPONENT_ARGUMENT = "net/minecraft/commands/arguments/ComponentArgument";
    static final String CLIENT_PLAYER = "net/minecraft/client/player/AbstractClientPlayer";
    static final String HOLDER = "net/minecraft/core/Holder";
    static final String CONTAINER_SCREEN = "net/minecraft/client/gui/screens/inventory/AbstractContainerScreen";
    static final String BLOCK_ENTITY = "net/minecraft/world/level/block/entity/BlockEntity";
    static final String CONTENTS = "net/minecraft/network/chat/ComponentContents";
    static final String PLAIN_CONTENTS = "net/minecraft/network/chat/contents/PlainTextContents";
    static final String PACK = "net/minecraft/server/packs/repository/Pack";
    static final String JIGSAW = "net/minecraft/world/level/levelgen/structure/pools/JigsawPlacement";
    static final String SAVED_DATA_TYPE = "net/minecraft/world/level/saveddata/SavedDataType";
    static final String PLAYER = "net/minecraft/world/entity/player/Player";
    static final String SLEEP_PROBLEM = PLAYER + "$BedSleepingProblem";
    static final String DIMENSION_TYPE = "net/minecraft/world/level/dimension/DimensionType";
    static final String BED_RULE = "net/minecraft/world/attribute/BedRule";
    static final String ITEM = "net/minecraft/world/item/Item";
    static final String ITEM_STACK = "net/minecraft/world/item/ItemStack";
    static final String JUKEBOX_SONG = "net/minecraft/world/item/JukeboxSong";
    static final String SCREEN = "net/minecraft/client/gui/screens/Screen";
    static final String CAMERA = "net/minecraft/client/Camera";
    static final String EXTRACTOR = "net/minecraft/client/gui/GuiGraphicsExtractor";
    static final String RENDER_SYSTEM = "com/mojang/blaze3d/systems/RenderSystem";
    static final String OLD_OPTION_ENUM = "net/minecraft/util/OptionEnum";
    static final String OPTION = "net/minecraft/client/OptionInstance";
    static final String OPTIONS_LIST = "net/minecraft/client/gui/components/OptionsList";
    static final String OLD_CREATE_BUTTON = "(Lnet/minecraft/client/Options;IIILjava/util/function/Consumer;)"
            + "Lnet/minecraft/client/gui/components/AbstractWidget;";
    static final String SLOT = "()Lnet/minecraft/world/inventory/Slot;";
    /** 1.21.1's pack metadata read, which took the current format number alone. */
    static final String OLD_READ_METADATA = "(Lnet/minecraft/server/packs/PackLocationInfo;L" + PACK + "$ResourcesSupplier;I)L" + PACK + "$Metadata;";
    /** 1.21.1's jigsaw assembly, which took one maximum distance from the start. */
    static final String OLD_ADD_PIECES = "(Lnet/minecraft/world/level/levelgen/structure/Structure$GenerationContext;Lnet/minecraft/core/Holder;"
            + "Ljava/util/Optional;ILnet/minecraft/core/BlockPos;ZLjava/util/Optional;I"
            + "Lnet/minecraft/world/level/levelgen/structure/pools/alias/PoolAliasLookup;"
            + "Lnet/minecraft/world/level/levelgen/structure/pools/DimensionPadding;"
            + "Lnet/minecraft/world/level/levelgen/structure/templatesystem/LiquidSettings;)Ljava/util/Optional;";
    static final String HOVER = "(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Style;II)V";
    static final String L_LEVEL = "Lnet/minecraft/world/level/Level;";
    static final String L_POS = "Lnet/minecraft/core/BlockPos;";

    /** The cut-down helpers of one host, kept across the several shims of one registration pass. */
    private record Helpers(Function<String, ClassNode> host, RebuiltHostLinks.Pruned pruned) {}

    private static volatile Helpers cached;

    private LegacyLinkGapsBridge() {}

    /** Registers each member the host lacks whose helper links there. */
    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        if (RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "1.20.5") < 0) return;
        // With no game class to read, as offline with no --mc-jar or --host-jar, no member can be checked.
        if (host.apply(ENTITY) == null) return;
        LegacyVanillaGapsOlderHosts.Members m = new LegacyVanillaGapsOlderHosts.Members(t, host, helpers(t, host));
        registerWorld(m);
        registerBedsAndItems(m);
        registerClient(m);
        m.helpers().register(t);
    }

    /** Colors, skies, TNT, culling boxes, text arguments, pack reads, jigsaws, Util calls, option enums, messages and holder tags. */
    static void registerWorld(LegacyVanillaGapsOlderHosts.Members m) {
        m.statik(VEC3, "fromRGB24", "(I)L" + VEC3 + ";", "1.21.11", WORLD);
        m.receiver(BIOME, "getSkyColor", "()I", "1.21.11", WORLD);
        // A Fabric 1.20.1 mod names the old explode under its 1.21.2 name, which returns whether the block was primed now.
        m.statik(TNT, "prime", "(" + L_LEVEL + L_POS + ")V", "1.21.2", WORLD);
        m.receiver(DISPLAY, "getBoundingBoxForCulling", "()L" + AABB + ";", "26.3", WORLD);
        m.statik(COMPONENT_ARGUMENT, "textComponent", "()L" + COMPONENT_ARGUMENT + ";", "1.20.5", WORLD);
        m.statik(PACK, "readPackMetadata", OLD_READ_METADATA, "1.21.11", WORLD);
        m.statik(JIGSAW, "addPieces", OLD_ADD_PIECES, "1.21.11", WORLD);
        // 26.1 keeps the identity transformation as a constant.
        m.statik("com/mojang/math/Transformation", "identity", "()Lcom/mojang/math/Transformation;", "26.1", WORLD);
        // 26.1 named saved data by id; a 1.21.5 to 1.21.11 mod built its type from the file name.
        String oldType = "(Ljava/lang/String;Ljava/util/function/Supplier;Lcom/mojang/serialization/Codec;"
                + "Lnet/minecraft/util/datafix/DataFixTypes;)";
        if (m.lacks(SAVED_DATA_TYPE, "<init>", oldType + "V") && m.keeps(WORLD, "savedDataType", oldType + "L" + SAVED_DATA_TYPE + ";")) {
            m.t().registerConstructorRedirect(SAVED_DATA_TYPE, oldType + "V", WORLD, "savedDataType", oldType + "L" + SAVED_DATA_TYPE + ";");
        }
        // 1.20.3 moved the empty text contents onto the plain text type, which is still a ComponentContents.
        if (!m.has(CONTENTS, "EMPTY") && m.host().apply(CONTENTS) != null && m.has(PLAIN_CONTENTS, "EMPTY")) {
            m.t().registerFieldRedirect(CONTENTS, "EMPTY", "L" + CONTENTS + ";", PLAIN_CONTENTS, "EMPTY", "L" + PLAIN_CONTENTS + ";");
        }
        // 1.20.5 moved Util's result unwrapping onto DataResult, and its shuffle takes any list; 1.21.11 moved Util itself.
        String util = m.host().apply("net/minecraft/util/Util") != null ? "net/minecraft/util/Util" : "net/minecraft/Util";
        m.statik(util, "getOrThrow", "(Lcom/mojang/serialization/DataResult;Ljava/util/function/Function;)Ljava/lang/Object;", "1.20.5", WORLD);
        String anyList = "(Ljava/util/List;Lnet/minecraft/util/RandomSource;)V";
        String arrayList = "(Lit/unimi/dsi/fastutil/objects/ObjectArrayList;Lnet/minecraft/util/RandomSource;)V";
        if (m.lacks(util, "shuffle", arrayList) && m.has(util, "shuffle", anyList)) {
            m.t().registerMethodRedirect(util, "shuffle", arrayList, util, "shuffle", anyList);
        }
        // 1.21.11 removed OptionEnum; a mod's own enum of option values implements the rebuilt one.
        if (m.host().apply(OLD_OPTION_ENUM) == null && m.helpers().hasClass(OPTION_ENUM)) {
            m.t().registerClassRedirect(OLD_OPTION_ENUM, OPTION_ENUM);
            m.t().limitClassRedirectToModsBefore(OLD_OPTION_ENUM, "1.21.11");
        }
        // 1.19 made every source take system messages only; servers, players and command blocks name the interface or themselves.
        String source = "net/minecraft/commands/CommandSource";
        String sendMessage = "(Lnet/minecraft/network/chat/Component;Ljava/util/UUID;)V";
        if (m.lacks(source, "sendMessage", sendMessage)) m.inherited(source, "sendMessage", sendMessage, "1.19", WORLD);
        // Forge's reverse tag lookup on a holder is NeoForge's tags(), with the same stream of tag keys.
        String stream = "()Ljava/util/stream/Stream;";
        if (m.lacks(HOLDER, "getTagKeys", stream) && m.has(HOLDER, "tags", stream)) {
            m.t().registerMethodRedirect(HOLDER, "getTagKeys", stream, HOLDER, "tags", stream);
        }
    }

    /** Beds, sleep problems, record players and crafting remainders, which block entities and blocks reach on the server thread. */
    static void registerBedsAndItems(LegacyVanillaGapsOlderHosts.Members m) {
        m.receiver(DIMENSION_TYPE, "bedWorks", "()Z", "26.1", BEDS);
        // 26.3 asks the player for the bed block, its state and the bed rule as well, and renamed the exploding rule.
        m.receiver(PLAYER, "startSleepInBed", "(" + L_POS + ")Lcom/mojang/datafixers/util/Either;", "26.3", BEDS);
        m.receiver(BED_RULE, "explodes", "()Z", "26.3", BEDS);
        // A mob's own class names the call, and 26.3 made it return whether the entity lay down.
        m.inherited("net/minecraft/world/entity/LivingEntity", "startSleeping", "(" + L_POS + ")V", "26.3", BEDS);
        // The problems became a record that kept four of the six constants; an old switch still asks for the enum's order.
        String problem = "L" + SLEEP_PROBLEM + ";";
        if (m.lacks(SLEEP_PROBLEM, "values", "()[" + problem) && m.helpers().hasClass(SLEEP_PROBLEMS)) {
            m.statik(SLEEP_PROBLEM, "values", "()[" + problem, "26.1", SLEEP_PROBLEMS);
            m.receiver(SLEEP_PROBLEM, "ordinal", "()I", "26.1", SLEEP_PROBLEMS);
            for (String field : List.of("NOT_POSSIBLE_HERE", "NOT_POSSIBLE_NOW")) {
                if (!m.has(SLEEP_PROBLEM, field)) m.t().registerFieldRedirect(SLEEP_PROBLEM, field, problem, SLEEP_PROBLEMS, field, problem);
            }
        }
        m.rename(SLEEP_PROBLEM, "getMessage", "()Lnet/minecraft/network/chat/Component;", "message", "26.1");
        // 26.1 reads a record's song from the stack alone, and keeps crafting remainders as templates.
        String stack = "L" + ITEM_STACK + ";";
        m.statik(JUKEBOX_SONG, "fromStack", "(Lnet/minecraft/core/HolderLookup$Provider;" + stack + ")Ljava/util/Optional;", "26.1", WORLD);
        m.receiver(ITEM, "getCraftingRemainder", "()" + stack, "26.1", WORLD);
    }

    /** Model names, option screens, hover tooltips, GUI lighting, line render types, the hovered slot and Forge's render box. */
    static void registerClient(LegacyVanillaGapsOlderHosts.Members m) {
        if (m.host().apply("net/minecraft/client/Minecraft") == null) return;
        // Mods call it on the local player as often as on the shared client player type.
        for (String owner : List.of(CLIENT_PLAYER, "net/minecraft/client/player/LocalPlayer", "net/minecraft/client/player/RemotePlayer")) {
            m.redirect(owner, "getModelName", "()Ljava/lang/String;", "(L" + CLIENT_PLAYER + ";)Ljava/lang/String;", "1.20.2", false, CLIENT);
        }
        // 26.1 asks the camera for the partial tick with the frame's delta tracker.
        m.receiver(CAMERA, "getPartialTickTime", "()F", "26.1", CLIENT);
        // A container screen names its tooltip call on its own class, which the rename to extractTooltip does not reach.
        String tooltip = "(L" + EXTRACTOR + ";II)V";
        if (m.lacks(CONTAINER_SCREEN, "renderTooltip", tooltip) && m.has(CONTAINER_SCREEN, "extractTooltip", tooltip)) {
            m.t().registerInheritedMethodRedirect(CONTAINER_SCREEN, "renderTooltip", tooltip, CONTAINER_SCREEN, "extractTooltip", tooltip);
            m.t().limitRedirectToModsBefore(CONTAINER_SCREEN, "renderTooltip", tooltip, "26.1");
        }
        // Option values shown by their own captions, button change callbacks, and the row index addBig returned.
        m.statik(OPTION, "forOptionEnum", "()L" + OPTION + "$CaptionBasedToString;", "1.21.11", OPTION_CALLS);
        m.receiver(OPTION, "createButton", OLD_CREATE_BUTTON, "26.2", OPTION_CALLS);
        m.receiver(OPTIONS_LIST, "addBig", "(L" + OPTION + ";)I", "1.20.2", OPTION_CALLS);
        // 26.1 dropped the hover effect draw, which the old call reaches under its extract rename.
        m.redirect(EXTRACTOR, "extractComponentHoverEffect", HOVER, "(L" + EXTRACTOR + ";" + HOVER.substring(1), "26.1", false, CLIENT);
        // 26.2 renamed the game renderer's getLighting() to lighting(); the copy that links on the host answers.
        m.statik(RENDER_SYSTEM, "setupGui3DDiffuseLighting", "(Lorg/joml/Vector3f;Lorg/joml/Vector3f;)V", "1.21.11", CLIENT,
                LIGHTING_BEFORE_262);
        // 1.21.11 turned the line render type constant into a factory on RenderTypes.
        String renderType = "net/minecraft/client/renderer/rendertype/RenderType";
        String renderTypes = "net/minecraft/client/renderer/rendertype/RenderTypes";
        if (m.host().apply(renderType) != null && !m.has(renderType, "LINES") && m.has(renderTypes, "lines", "()L" + renderType + ";")) {
            m.t().registerFieldRedirect(renderType, "LINES", "L" + renderType + ";", renderTypes, "lines", "()L" + renderType + ";");
        }
        // Forge's slot under the mouse is NeoForge 26.3's hovered slot getter.
        if (m.lacks(CONTAINER_SCREEN, "getSlotUnderMouse", SLOT) && m.has(CONTAINER_SCREEN, "getHoveredSlot", SLOT)) {
            m.t().registerMethodRedirect(CONTAINER_SCREEN, "getSlotUnderMouse", SLOT, CONTAINER_SCREEN, "getHoveredSlot", SLOT);
        }
        // Only a call naming BlockEntity itself: a mod's own block entity that declares the box still answers its own call.
        // No version limit: Forge keeps the method, so only a host without it, NeoForge, registers the row.
        String bounds = "()L" + AABB + ";";
        String boundsHelper = "(L" + BLOCK_ENTITY + ";)L" + AABB + ";";
        if (m.keeps(RENDER_BOUNDS, "superRenderBoundingBox", boundsHelper)
                && m.receiver(BLOCK_ENTITY, "getRenderBoundingBox", bounds, null, RENDER_BOUNDS)) {
            // The helper runs a mod's own override, so that override's super call takes the box without it.
            m.t().registerSuperCallHelper(RENDER_BOUNDS, "getRenderBoundingBox", boundsHelper, "superRenderBoundingBox");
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
}
