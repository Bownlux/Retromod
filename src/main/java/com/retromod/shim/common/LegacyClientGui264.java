/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.MethodVisitor;

import static org.objectweb.asm.Opcodes.*;

/** Client GUI members 26.4 removed or reshaped outside the renderer: text fields, signs, merchants, tabs, lists, debug and sound. */
public final class LegacyClientGui264 {

    static final String ROOT = RebuiltApiClasses.ROOT + "minecraft/client/";
    static final String TEXT_FIELD = ROOT + "gui/font/LegacyTextFieldHelper";
    static final String SIGNS = ROOT + "gui/screens/inventory/LegacySignEditing";
    static final String MERCHANTS = ROOT + "gui/screens/inventory/LegacyMerchantScreens";
    static final String SOUND_DEBUG = ROOT + "sounds/LegacySoundDebug";
    static final String CLIENT_LEVELS = ROOT + "multiplayer/LegacyClientLevels";
    static final String DEBUG_ENTRIES = ROOT + "gui/components/debug/LegacyDebugEntries";
    static final String EXTRACTORS = ROOT + "gui/LegacyGuiExtractors";
    static final String CENTERED_ICON = ROOT + "gui/components/LegacyCenteredIconButton";
    static final String RECIPE_CALLS = ROOT + "gui/screens/recipebook/LegacyRecipeBookCalls";
    static final String PRIVATE_CALLS = ROOT + "gui/LegacyPrivateGuiCalls";
    static final String SHAPES = ROOT + "gui/LegacyGuiShapes264";
    static final String VALUE_SETS = ROOT + "LegacyOptionValueSets";
    static final String VALUE_SETTER = ROOT + "LegacyOptionValueSetter";
    static final String COLOR_LERPERS = ROOT + "color/LegacyColorLerpers";
    static final String TAB_BARS = ROOT + "gui/components/tabs/LegacyTabBars";

    private static final String GUI = "net/minecraft/client/gui/";
    private static final String G = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
    private static final String COMPONENTS = GUI + "components/";
    private static final String SCREENS = GUI + "screens/";
    private static final String COMPONENT = "Lnet/minecraft/network/chat/Component;";
    // The first Minecraft whose tab bar keeps its tabs in a frame of rows and is a widget with its own width.
    static final String FIRST_FRAMED_TAB_BAR = "26.2";
    private static final String OPTION = "net/minecraft/client/OptionInstance";
    private static final String OLD_TEXT_FIELD = GUI + "font/TextFieldHelper";
    private static final String PIPELINE = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;";
    private static final String OLD_PIPELINE = "Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;";

    private LegacyClientGui264() {}

    /** Registers the 26.4 forms; LegacyOldGui264 calls it from the 26.4 shim, so older hosts never take them. */
    public static void register(RetromodTransformer t) {
        for (String rebuilt : new String[] {TEXT_FIELD, SIGNS, MERCHANTS, SOUND_DEBUG, CLIENT_LEVELS, DEBUG_ENTRIES, EXTRACTORS,
                CENTERED_ICON, RECIPE_CALLS, PRIVATE_CALLS, SHAPES, VALUE_SETS, VALUE_SETTER, COLOR_LERPERS, TAB_BARS}) {
            RebuiltApiClasses.registerTree(t, rebuilt);
        }
        // 26.4 removed TextFieldHelper; mods build their own text fields on the rebuilt one.
        t.registerClassRedirect(OLD_TEXT_FIELD, TEXT_FIELD);
        t.registerClassRedirect(OLD_TEXT_FIELD + "$CursorStep", TEXT_FIELD + "$CursorStep");
        registerSigns(t);
        registerMerchants(t);
        registerLists(t);
        registerTabBar(t);
        registerExtractor(t);
        registerHud(t);
        registerDebugEntries(t);
        registerSounds(t);
        registerClientLevel(t);
        registerRecipeBook(t);
        registerOptions(t);
        // The centered icon button became an icon-only display state; the rebuilt subclass keeps the old constructor.
        t.registerClassRedirect(COMPONENTS + "SpriteIconButton$CenteredIcon", CENTERED_ICON);
        String builder = "L" + COMPONENTS + "SpriteIconButton$Builder;";
        t.registerMethodRedirect(COMPONENTS + "SpriteIconButton$Builder", "spriteOffset", "(II)" + builder, SHAPES, "spriteOffset",
                "(" + builder + "II)" + builder, true);
        // A social list entry became a friends entry, whose name and id getters dropped the get prefix.
        String entry = SCREENS + "social/PlayerEntry";
        t.registerMethodRedirect(entry, "getPlayerName", "()Ljava/lang/String;", entry, "playerName", "()Ljava/lang/String;");
        t.registerMethodRedirect(entry, "getPlayerId", "()Ljava/util/UUID;", entry, "playerId", "()Ljava/util/UUID;");
        // 26.4 posts its presence when the status changes, so an old request to refresh it has nothing left to do.
        t.registerRemovedMethodNeutralize(SCREENS + "social/PresenceHandler", "tryUpdatePresence", "()V");
        String colorType = "net/minecraft/client/color/ColorLerper$Type";
        t.registerTypedFieldStaticBridge(colorType, "colorByDye", "Ljava/util/Map;", COLOR_LERPERS, "colorByDye",
                "(L" + colorType + ";)Ljava/util/Map;", "setColorByDye", "(L" + colorType + ";Ljava/util/Map;)V");
    }

    // 26.4 edits each sign line in its own box; the old line index, field and setter reach the focused box.
    private static void registerSigns(RetromodTransformer t) {
        String screen = SCREENS + "inventory/AbstractSignEditScreen";
        String self = "(L" + screen + ";";
        t.registerTypedFieldStaticBridge(screen, "line", "I", SIGNS, "line", self + ")I", "setLine", self + "I)V");
        // The field names the old class until the class redirect rewrites it, so both spellings register.
        for (String field : new String[] {"L" + OLD_TEXT_FIELD + ";", "L" + TEXT_FIELD + ";"}) {
            t.registerTypedFieldStaticBridge(screen, "signField", field, SIGNS, "signField", self + ")L" + TEXT_FIELD + ";",
                    null, null);
        }
        t.registerInheritedMethodRedirect(screen, "setMessage", "(Ljava/lang/String;)V", SIGNS, "setMessage",
                self + "Ljava/lang/String;)V");
    }

    // 26.4 lists every trade as a button in a scrolling layout and selects one by index.
    private static void registerMerchants(RetromodTransformer t) {
        String screen = SCREENS + "inventory/MerchantScreen";
        String button = screen + "$TradeOfferButton";
        String self = "(L" + screen + ";";
        t.registerTypedFieldStaticBridge(screen, "shopItem", "I", MERCHANTS, "shopItem", self + ")I", "setShopItem", self + "I)V");
        t.registerTypedFieldStaticBridge(screen, "scrollOff", "I", MERCHANTS, "scrollOff", self + ")I", "setScrollOff", self + "I)V");
        String buttons = "[L" + button + ";";
        t.registerTypedFieldStaticBridge(screen, "tradeOfferButtons", buttons, MERCHANTS, "tradeOfferButtons",
                self + ")" + buttons, null, null);
        t.registerInheritedMethodRedirect(screen, "postButtonClick", "()V", MERCHANTS, "postButtonClick", self + ")V");
        // The button is package-private on both hosts, so the helpers take it as an object.
        t.registerTypedFieldStaticBridge(button, "index", "I", MERCHANTS, "index", "(Ljava/lang/Object;)I", null, null);
        t.registerMethodRedirect(button, "getIndex", "()I", MERCHANTS, "index", "(Ljava/lang/Object;)I", true);
        t.registerMethodRedirect(button, "extractToolTip", "(" + G + "II)V", MERCHANTS, "extractToolTip",
                "(Ljava/lang/Object;" + G + "II)V", true);
    }

    // List narration lost its position helper, and the level loading screen's chunk map takes a flag 26.4 passes as false.
    private static void registerLists(RetromodTransformer t) {
        String list = COMPONENTS + "AbstractSelectionList";
        String output = "Lnet/minecraft/client/gui/narration/NarrationElementOutput;";
        t.registerInheritedMethodRedirect(list, "narrateListElementPosition", "(" + output + "L" + list + "$Entry;)V", SHAPES,
                "narrateListElementPosition", "(L" + list + ";" + output + "Ljava/lang/Object;)V");
        String chunks = "(" + G + "IIIILnet/minecraft/server/level/progress/ChunkLoadStatusView;)V";
        t.registerMethodRedirect(SCREENS + "LevelLoadingScreen", "extractChunksForRendering", chunks, SHAPES,
                "extractChunksForRendering", chunks);
    }

    // 26.4's tab bar takes tab groups by alignment and a name; the old lists become one group at the start.
    private static void registerTabBar(RetromodTransformer t) {
        String bar = COMPONENTS + "tabs/MenuTabBar";
        String manager = "Lnet/minecraft/client/gui/components/tabs/TabManager;";
        String oldDesc = "(IIII" + manager + "Lcom/google/common/collect/ImmutableList;Lcom/google/common/collect/ImmutableList;)V";
        t.registerConstructorRedirect(bar, oldDesc, TAB_BARS, "menuTabBar",
                "(IIII" + manager + "Ljava/util/List;Ljava/util/List;)L" + bar + ";");
        t.registerSuperConstructorAdapter(bar, oldDesc, "(IIII" + manager + "Ljava/util/Map;" + COMPONENT + ")V",
                LegacyClientGui264::tabGroups);
        registerOldFullWidthBar(t, bar, manager);
    }

    // 26.1's bar took only its width and tabs, through a constructor an access widener opened. It sized and centered
    // its tabs itself, which on 26.4 only the menu tab bar does, so a bar built that way is a menu tab bar.
    private static void registerOldFullWidthBar(RetromodTransformer t, String menuBar, String manager) {
        String navigation = COMPONENTS + "tabs/TabNavigationBar";
        String widthAndTabs = "(I" + manager + "Ljava/lang/Iterable;)";
        t.registerConstructorRedirect(navigation, widthAndTabs + "V", TAB_BARS, "oldBar", widthAndTabs + "L" + navigation + ";");
        // A subclass moves onto the menu tab bar, whose public constructor then takes the old arguments. A mixin keeps
        // the base its target has.
        t.registerSuperclassRebaseSkippingMixins(navigation, menuBar);
        t.limitSuperclassRebaseToModsBefore(navigation, FIRST_FRAMED_TAB_BAR);
        // Only a call to 26.1's constructor proves the old shape. 26.2's and 26.3's bar constructor has the descriptor
        // of the 26.3 menu tab bar constructor that registerTabBar rewrites.
        t.limitSuperclassRebaseToConstructors(navigation, widthAndTabs + "V");
        t.registerSuperConstructorAdapter(menuBar, widthAndTabs + "V", "(IIII" + manager + "Ljava/util/Map;" + COMPONENT + ")V",
                LegacyClientGui264::oldBarArguments);
        // An old accessor reads the bar's row of tabs and its width, which 26.2 moved into a frame and into the widget.
        String self = "(L" + navigation + ";)";
        String row = "Lnet/minecraft/client/gui/layouts/LinearLayout;";
        t.registerExactTypedFieldStaticBridge(navigation, "layout", row, TAB_BARS, "rowLayout", self + row, null, null);
        t.limitStaticFieldBridgeToModsBefore(navigation, "layout", FIRST_FRAMED_TAB_BAR);
        t.registerExactTypedFieldStaticBridge(navigation, "width", "I", TAB_BARS, "width", self + "I", null, null);
        t.limitStaticFieldBridgeToModsBefore(navigation, "width", FIRST_FRAMED_TAB_BAR);
    }

    // [.., width, manager, tabs] -> [.., 0, 0, width, 24, manager, groups, an empty name], 26.1's bar shape.
    static void oldBarArguments(MethodVisitor mv) {
        String arguments = TAB_BARS + "$OldBar";
        mv.visitMethodInsn(INVOKESTATIC, TAB_BARS, "oldBarArguments",
                "(ILnet/minecraft/client/gui/components/tabs/TabManager;Ljava/lang/Iterable;)L" + arguments + ";", false);
        // Each value goes in under the holder, which stays on top until its last field is read.
        pushUnder(mv, () -> mv.visitInsn(ICONST_0));
        pushUnder(mv, () -> mv.visitInsn(ICONST_0));
        pushUnder(mv, () -> readArgument(mv, arguments, "width", "I"));
        pushUnder(mv, () -> mv.visitIntInsn(BIPUSH, 24));
        pushUnder(mv, () -> readArgument(mv, arguments, "manager", "Lnet/minecraft/client/gui/components/tabs/TabManager;"));
        mv.visitMethodInsn(INVOKEVIRTUAL, arguments, "groups", "()Ljava/util/Map;", false);
        mv.visitMethodInsn(INVOKESTATIC, "net/minecraft/network/chat/Component", "empty",
                "()Lnet/minecraft/network/chat/MutableComponent;", true);
    }

    // [.., holder] -> [.., value, holder] for a one-slot value.
    private static void pushUnder(MethodVisitor mv, Runnable push) {
        push.run();
        mv.visitInsn(SWAP);
    }

    // [.., holder] -> [.., holder, holder.name()].
    private static void readArgument(MethodVisitor mv, String arguments, String name, String desc) {
        mv.visitInsn(DUP);
        mv.visitMethodInsn(INVOKEVIRTUAL, arguments, name, "()" + desc, false);
    }

    // [.., buttons, tabs] -> [.., groups, an empty name].
    static void tabGroups(MethodVisitor mv) {
        mv.visitMethodInsn(INVOKESTATIC, TAB_BARS, "groups",
                "(Ljava/util/List;Ljava/util/List;)Ljava/util/Map;", false);
        mv.visitMethodInsn(INVOKESTATIC, "net/minecraft/network/chat/Component", "empty",
                "()Lnet/minecraft/network/chat/MutableComponent;", true);
    }

    // The extractor's pose-sharing constructor and the glyph pipelines, which 26.4 wraps in a GuiPipeline.
    private static void registerExtractor(RetromodTransformer t) {
        String extractor = GUI + "GuiGraphicsExtractor";
        String args = "Lnet/minecraft/client/Minecraft;Lorg/joml/Matrix3x2fStack;"
                + "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;II";
        // A subclass's super call is rewritten by LegacyClientGui264Adapter, which keeps the pose after the call.
        t.registerConstructorRedirect(extractor, "(" + args + ")V", EXTRACTORS, "create", "(" + args + ")L" + extractor + ";");
        String pipelines = Mc26_3To26_4CoreMoves.GUI_PIPELINES;
        for (String owner : new String[] {"TextRenderable", "TextRenderable$Styled", "PlainTextRenderable"}) {
            for (String old : new String[] {OLD_PIPELINE, PIPELINE}) {
                t.registerMethodRedirect(GUI + "font/" + owner, "guiPipeline", "()" + old, pipelines, "guiPipeline",
                        "(L" + GUI + "font/TextRenderable;)" + PIPELINE, true);
            }
        }
        for (String old : new String[] {OLD_PIPELINE, PIPELINE}) {
            t.registerMethodRedirect(GUI + "font/GlyphRenderTypes", "guiPipeline", "()" + old, pipelines, "guiPipeline",
                    "(L" + GUI + "font/GlyphRenderTypes;)" + PIPELINE, true);
        }
        // 26.3's tooltip with a title flag; 26.4 counts title lines in its private draw.
        String tooltip = "Lnet/minecraft/client/gui/Font;Ljava/util/List;Ljava/util/Optional;IILnet/minecraft/resources/Identifier;Z";
        t.registerMethodRedirect(extractor, "setTooltipForNextFrame", "(" + tooltip + ")V", LegacyOldScreens264.PRIVATE_DRAWS,
                "setTooltipForNextFrame", "(L" + extractor + ";" + tooltip + ")V", true);
    }

    // HUD and widget calls an access widener opened, now private or reading the frame's timing from the extractor.
    private static void registerHud(RetromodTransformer t) {
        String hud = GUI + "Hud";
        String tracker = "Lnet/minecraft/client/DeltaTracker;";
        t.registerArgDropMethodRedirect(hud, "extractRenderState", "(" + G + tracker + ")V", hud, "extractRenderState", "(" + G + ")V");
        t.registerMethodRedirect(hud, "extractOverlayMessage", "(" + G + tracker + ")V", PRIVATE_CALLS, "extractOverlayMessage",
                "(L" + hud + ";" + G + tracker + ")V", true);
        String overlay = COMPONENTS + "PlayerTabOverlay";
        String scores = "Lnet/minecraft/world/scores/Scoreboard;Lnet/minecraft/world/scores/Objective;";
        t.registerMethodRedirect(overlay, "extractRenderState", "(" + G + "I" + scores + ")V", PRIVATE_CALLS, "extractRenderState",
                "(L" + overlay + ";" + G + "I" + scores + ")V", true);
        String state = "Lnet/minecraft/client/renderer/entity/state/EntityRenderState;";
        t.registerMethodRedirect(SCREENS + "inventory/InventoryScreen", "extractRenderState",
                "(Lnet/minecraft/world/entity/LivingEntity;)" + state, PRIVATE_CALLS, "inventoryRenderState",
                "(Lnet/minecraft/world/entity/LivingEntity;)" + state);
        String holder = COMPONENTS + "WidgetTooltipHolder";
        String positioner = "Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;";
        String area = "Lnet/minecraft/client/gui/navigation/ScreenRectangle;";
        t.registerMethodRedirect(holder, "createTooltipPositioner", "(" + area + "ZZ)" + positioner, PRIVATE_CALLS,
                "createTooltipPositioner", "(L" + holder + ";" + area + "ZZ)" + positioner, true);
        String tooltip = COMPONENTS + "Tooltip";
        t.registerTypedFieldStaticBridge(tooltip, "message", COMPONENT, PRIVATE_CALLS, "message", "(L" + tooltip + ";)" + COMPONENT,
                null, null);
    }

    // The debug entries became a registry named by key; the old map, list and status reads go through ids.
    private static void registerDebugEntries(RetromodTransformer t) {
        String entries = COMPONENTS + "debug/DebugScreenEntries";
        t.registerStaticFieldBridge(entries, "ENTRIES_BY_ID", DEBUG_ENTRIES, "entriesById", "()Ljava/util/Map;", null, null);
        t.registerMethodRedirect(entries, "allEntries", "()Ljava/util/Map;", DEBUG_ENTRIES, "allEntries", "()Ljava/util/Map;");
        String list = COMPONENTS + "debug/DebugScreenEntryList";
        String status = "Lnet/minecraft/client/gui/components/debug/DebugScreenEntryStatus;";
        String id = "Lnet/minecraft/resources/Identifier;";
        t.registerMethodRedirect(list, "getStatus", "(" + id + ")" + status, DEBUG_ENTRIES, "getStatus",
                "(L" + list + ";" + id + ")" + status, true);
    }

    // The channel counts became a debug line, and a sound list's subtitle a text, also for an old subclass's super call.
    private static void registerSounds(RetromodTransformer t) {
        String manager = "net/minecraft/client/sounds/SoundManager";
        t.registerMethodRedirect(manager, "getChannelDebugString", "()Ljava/lang/String;", SOUND_DEBUG, "channelDebugString",
                "(L" + manager + ";)Ljava/lang/String;", true);
        t.registerSuperConstructorAdapter("net/minecraft/client/sounds/WeighedSoundEvents",
                "(Lnet/minecraft/resources/Identifier;Ljava/lang/String;)V", "(" + COMPONENT + ")V", LegacyClientGui264::subtitle);
    }

    // [.., location, subtitle key] -> [.., the translated subtitle], as LegacyOldScreens264's constructor redirect builds it.
    static void subtitle(MethodVisitor mv) {
        int spill = RetromodTransformer.CONSTRUCTOR_ARG_SPILL_SLOT + 40;
        mv.visitVarInsn(ASTORE, spill);
        mv.visitInsn(POP);
        mv.visitVarInsn(ALOAD, spill);
        mv.visitMethodInsn(INVOKESTATIC, LegacyOldScreens264.HELPER, "subtitle", "(Ljava/lang/String;)" + COMPONENT, false);
    }

    // 26.4's client level no longer takes the debug world flag or the biome zoom seed.
    private static void registerClientLevel(RetromodTransformer t) {
        String level = "net/minecraft/client/multiplayer/ClientLevel";
        String head = "Lnet/minecraft/client/multiplayer/ClientPacketListener;L" + level + "$ClientLevelData;"
                + "Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/core/Holder;II"
                + "Lnet/minecraft/client/renderer/extract/LevelExtractor;";
        t.registerConstructorRedirect(level, "(" + head + "ZJI)V", CLIENT_LEVELS, "clientLevel", "(" + head + "ZJI)L" + level + ";");
        t.registerSuperConstructorAdapter(level, "(" + head + "ZJI)V", "(" + head + "I)V", LegacyClientGui264::dropDebugAndSeed);
        String data = level + "$ClientLevelData";
        t.registerMethodRedirect(data, "getHorizonHeight", "(Lnet/minecraft/world/level/LevelHeightAccessor;)D", CLIENT_LEVELS,
                "getHorizonHeight", "(L" + data + ";Lnet/minecraft/world/level/LevelHeightAccessor;)D", true);
    }

    // [.., debug, seed, sea level] -> [.., sea level].
    static void dropDebugAndSeed(MethodVisitor mv) {
        int spill = RetromodTransformer.CONSTRUCTOR_ARG_SPILL_SLOT + 40;
        mv.visitVarInsn(ISTORE, spill);
        mv.visitInsn(POP2);
        mv.visitInsn(POP);
        mv.visitVarInsn(ILOAD, spill);
    }

    // 26.4's book is a widget that clicks slot widgets, and its page no longer keeps the last clicked recipe.
    private static void registerRecipeBook(RetromodTransformer t) {
        String book = SCREENS + "recipebook/RecipeBookComponent";
        String self = "(L" + book + ";";
        t.registerInheritedMethodRedirect(book, "slotClicked", "(Lnet/minecraft/world/inventory/Slot;)V", RECIPE_CALLS,
                "slotClicked", self + "Lnet/minecraft/world/inventory/Slot;)V");
        t.registerInheritedMethodRedirect(book, "updateScreenPosition", "(II)I", RECIPE_CALLS, "updateScreenPosition", self + "II)I");
        String page = SCREENS + "recipebook/RecipeBookPage";
        String recipe = "Lnet/minecraft/world/item/crafting/display/RecipeDisplayId;";
        String collection = "Lnet/minecraft/client/gui/screens/recipebook/RecipeCollection;";
        t.registerMethodRedirect(page, "getLastClickedRecipe", "()" + recipe, RECIPE_CALLS, "getLastClickedRecipe",
                "(L" + page + ";)" + recipe, true);
        t.registerMethodRedirect(page, "getLastClickedRecipeCollection", "()" + collection, RECIPE_CALLS,
                "getLastClickedRecipeCollection", "(L" + page + ";)" + collection, true);
    }

    // Option value sets hand out a button factory on 26.4; the old setter, builders and social key keep their 26.3 roles.
    private static void registerOptions(RetromodTransformer t) {
        t.registerFieldRedirect("net/minecraft/client/Options", "keySocialInteractions", "net/minecraft/client/Options",
                "keyOtherPlayers");
        String cycle = OPTION + "$CycleableValueSet";
        t.registerClassRedirect(cycle + "$ValueSetter", VALUE_SETTER);
        for (String setter : new String[] {"L" + cycle + "$ValueSetter;", "L" + VALUE_SETTER + ";"}) {
            t.registerInheritedMethodRedirect(cycle, "valueSetter", "()" + setter, VALUE_SETS, "valueSetter",
                    "(Ljava/lang/Object;)L" + VALUE_SETTER + ";");
        }
        String button = "(L" + OPTION + "$TooltipSupplier;Lnet/minecraft/client/Options;IIIL" + OPTION
                + "$ValueUpdateListener;)Ljava/util/function/Function;";
        String helper = "(Ljava/lang/Object;" + button.substring(1);
        for (String set : new String[] {OPTION + "$ValueSet", cycle, OPTION + "$SliderableValueSet"}) {
            t.registerInheritedMethodRedirect(set, "createButton", button, VALUE_SETS, "createButton", helper);
        }
        // A set's own builder that calls 26.3's default as super gets 26.4's button, not its own builder again.
        t.registerSuperCallHelper(VALUE_SETS, "createButton", helper, "superCreateButton");
    }
}
