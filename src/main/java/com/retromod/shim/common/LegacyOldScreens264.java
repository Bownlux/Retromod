/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

import static org.objectweb.asm.Opcodes.*;

/** Container screen, recipe book, inventory, widget, GUI draw, sound and server address members 26.4 moved, hid or reshaped. */
public final class LegacyOldScreens264 {

    static final String HELPER = "com/retromod/generated/LegacyOldScreens264";
    static final String RECIPE_TABS = RebuiltApiClasses.ROOT + "minecraft/client/gui/screens/recipebook/LegacyRecipeBookTabs";
    static final String PRIVATE_DRAWS = RebuiltApiClasses.ROOT + "minecraft/client/gui/LegacyGuiPrivateDraws";
    static final String CONTAINER_SLOTS = RebuiltApiClasses.ROOT + "minecraft/client/gui/screens/inventory/LegacyContainerSlots";
    static final String HOVERED_SLOT = RebuiltApiClasses.ROOT + "minecraft/client/gui/screens/inventory/LegacyHoveredSlot";

    private static final String ID = "Lnet/minecraft/resources/Identifier;";
    private static final String GUI = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
    private static final String SCREENS = "net/minecraft/client/gui/screens/";
    private static final String CONTAINER_SCREEN = SCREENS + "inventory/AbstractContainerScreen";
    private static final String INVENTORY_SCREEN = SCREENS + "inventory/InventoryScreen";
    private static final String RECIPE_BOOK = SCREENS + "recipebook/RecipeBookComponent";
    private static final String PORTRAIT = SCREENS + "social/EntityPortraitWidget";
    private static final String SOUND_MANAGER = "net/minecraft/client/sounds/SoundManager";
    private static final String SERVER_ADDRESS = "net/minecraft/client/multiplayer/resolver/ServerAddress";
    private static final String QUERY = "net/minecraft/network/QueryProperties";
    private static final String EXTRACTOR = "net/minecraft/client/gui/GuiGraphicsExtractor";
    private static final String COMPONENTS = "net/minecraft/client/gui/components/";
    private static final String LIST = COMPONENTS + "AbstractSelectionList";
    private static final String ENCHANTMENT = SCREENS + "inventory/EnchantmentScreen";
    private static final String SCROLLABLE = COMPONENTS + "ScrollableLayout";
    private static final String SCROLL_AREA = COMPONENTS + "AbstractScrollArea";
    private static final String SOUND_EVENTS = "net/minecraft/client/sounds/WeighedSoundEvents";
    private static final String TAB_MANAGER = "Lnet/minecraft/client/gui/components/tabs/TabManager;";
    private static final String TAB = "Lnet/minecraft/client/gui/components/tabs/Tab;";
    private static final String COMPONENT = "Lnet/minecraft/network/chat/Component;";
    // The tab buttons that took their title from the tab, and take it as an argument on 26.4.
    private static final String MENU_TAB_BUTTON = COMPONENTS + "tabs/MenuTabBar$MenuTabButton";
    private static final String[] TAB_BUTTONS = {COMPONENTS + "TabButton", MENU_TAB_BUTTON};
    private static final String SPRITE = "Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;";
    private static final String SLOT = "Lnet/minecraft/world/inventory/Slot;";
    private static final String STACK = "Lnet/minecraft/world/item/ItemStack;";

    // The extractor's private draws mods open with an access widener, by name and what follows the pipeline.
    private static final String[][] PRIVATE_DRAWS_26_3 = {
        {"blitNineSlicedSprite", SPRITE + "Lnet/minecraft/client/resources/metadata/gui/GuiSpriteScaling$NineSlice;IIIII"},
        {"blitTiledSprite", SPRITE + "IIIIIIIIIII"},
        {"blitSprite", SPRITE + "IIIIIIIII"},
        {"innerBlit", ID + "IIIIFFFFI"},
        {"innerBlit", "Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lcom/mojang/renderpearl/api/textures/GpuSampler;IIIIFFFFI"},
        {"innerTiledBlit", "Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lcom/mojang/renderpearl/api/textures/GpuSampler;IIIIIIFFFFI"},
        {"innerFill", "Lnet/minecraft/client/gui/render/TextureSetup;IIIIILjava/lang/Integer;"},
    };

    // Identifiers 26.4 hid or moved, by the name of the getter that stands in for each, read from the 26.4 jar.
    private static final String[][] IDENTIFIERS = {
        {CONTAINER_SCREEN, "SLOT_HIGHLIGHT_BACK_SPRITE", "slotHighlightBack", "container/slot_highlight_back"},
        {CONTAINER_SCREEN, "SLOT_HIGHLIGHT_FRONT_SPRITE", "slotHighlightFront", "container/slot_highlight_front"},
        {SCREENS + "Screen", "INWORLD_HEADER_SEPARATOR", "inworldHeaderSeparator", "textures/gui/inworld_header_separator.png"},
        {SCREENS + "Screen", "INWORLD_FOOTER_SEPARATOR", "inworldFooterSeparator", "textures/gui/inworld_footer_separator.png"},
        {LIST, "MENU_LIST_BACKGROUND", "menuListBackground", "textures/gui/menu_list_background.png"},
        {LIST, "INWORLD_MENU_LIST_BACKGROUND", "inworldMenuListBackground", "textures/gui/inworld_menu_list_background.png"},
        {ENCHANTMENT, "ENCHANTMENT_SLOT_SPRITE", "enchantmentSlot", "container/enchanting_table/enchantment_slot"},
        {ENCHANTMENT, "ENCHANTMENT_SLOT_DISABLED_SPRITE", "enchantmentSlotDisabled",
                "container/enchanting_table/enchantment_slot_disabled"},
        {ENCHANTMENT, "ENCHANTMENT_SLOT_HIGHLIGHTED_SPRITE", "enchantmentSlotHighlighted",
                "container/enchanting_table/enchantment_slot_highlighted"},
    };

    // SoundManager's empty sounds, by name and type; LegacyEmptySounds keeps them under the same names.
    private static final String[][] EMPTY_SOUNDS = {
        {"EMPTY_SOUND_LOCATION", ID}, {"EMPTY_SOUND", "Lnet/minecraft/client/resources/sounds/Sound;"},
        {"INTENTIONALLY_EMPTY_SOUND_LOCATION", ID},
        {"INTENTIONALLY_EMPTY_SOUND_EVENT", "Lnet/minecraft/client/sounds/WeighedSoundEvents;"},
        {"INTENTIONALLY_EMPTY_SOUND", "Lnet/minecraft/client/resources/sounds/Sound;"},
    };

    private LegacyOldScreens264() {}

    /** Registers the 26.4 forms; LegacyOldGui264 calls it from the 26.4 shim. */
    public static void register(RetromodTransformer t) {
        t.registerSyntheticClass(HELPER, generateHelper());
        // The constants are private on 26.4 or live on the slot widget, so an old read fails; it gets the same id.
        // A subclass reads one through its own name, as Easy Magic's enchanting screen does, so those match too.
        for (String[] id : IDENTIFIERS) {
            t.registerInheritedStaticFieldRedirect(id[0], id[1], ID, HELPER, id[2], "()" + ID);
        }
        LegacyOldClient264Adapter.register(t);
        for (String[] sound : EMPTY_SOUNDS) {
            t.registerFieldRedirect(SOUND_MANAGER, sound[0], sound[1], LegacyOldClient264Adapter.EMPTY_SOUNDS, sound[0], sound[1]);
        }
        registerRecipeBook(t);
        registerContainerScreens(t);
        registerPauseScreen(t);
        registerInventoryScreen(t);
        registerPrivateDraws(t);
        registerCycleButtonConstructor(t);
        registerConstructors(t);
        // The suggestion context keeps a permission set and renamed its custom suggestions getter.
        String suggestions = "net/minecraft/client/multiplayer/ClientSuggestionContext";
        t.registerMethodRedirect(suggestions, "hasPermission", "(I)Z", LegacyCommandSourceBridge.HAS_PERMISSION_BRIDGE,
                "hasPermission", "(Ljava/lang/Object;I)Z", true);
        for (String old : new String[] {"getCustomTabSuggestions", "getCustomTabSugggestions"}) {
            t.registerMethodRedirect(suggestions, old, "()Ljava/util/Collection;", suggestions, "customTabSuggestions",
                    "()Ljava/util/Collection;");
        }
        // A server address carries query properties now; an old one has none.
        t.registerConstructorRedirect(SERVER_ADDRESS, "(Ljava/lang/String;I)V", HELPER, "serverAddress",
                "(Ljava/lang/String;I)L" + SERVER_ADDRESS + ";");
    }

    // The book became a widget placed at its old origin, and its category tabs became a tab bar's buttons.
    private static void registerRecipeBook(RetromodTransformer t) {
        t.registerMethodRedirect(RECIPE_BOOK, "getXOrigin", "()I", RECIPE_BOOK, "getX", "()I");
        t.registerMethodRedirect(RECIPE_BOOK, "getYOrigin", "()I", RECIPE_BOOK, "getY", "()I");
        RebuiltApiClasses.registerTree(t, RECIPE_TABS);
        t.registerTypedFieldStaticBridge(RECIPE_BOOK, "tabButtons", "Ljava/util/List;", RECIPE_TABS, "tabButtons",
                "(L" + RECIPE_BOOK + ";)Ljava/util/List;", null, null);
        t.registerClassRedirect(SCREENS + "recipebook/RecipeBookTabButton", "net/minecraft/client/gui/components/TabButton");
        // The old tab's private sprites, which tab buttons such as SkyBlocker's read through an access widener.
        for (String owner : new String[] {SCREENS + "recipebook/RecipeBookTabButton", COMPONENTS + "TabButton"}) {
            t.registerStandInStaticFieldBridge(owner, "SPRITES", RECIPE_TABS, "tabSprites",
                    "()Lnet/minecraft/client/gui/components/WidgetSprites;");
        }
        // The book works out whether the screen is too narrow for it.
        String minecraft = "Lnet/minecraft/client/Minecraft;";
        t.registerArgDropMethodRedirect(RECIPE_BOOK, "init", "(II" + minecraft + "Z)V", RECIPE_BOOK, "init", "(II" + minecraft + ")V");
    }

    // 26.4's screens draw, hover and click through one widget per slot; the old slot calls reach those widgets.
    // A mod screen that overrides one of these keeps its own, which its own calls still run.
    private static void registerContainerScreens(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, CONTAINER_SLOTS);
        String screen = "(L" + CONTAINER_SCREEN + ";";
        // Slot widgets draw their own tooltips, so the old call has nothing left to draw.
        t.registerInheritedMethodRedirect(CONTAINER_SCREEN, "extractTooltip", "(" + GUI + "II)V", HELPER, "extractTooltip",
                screen + GUI + "II)V");
        t.registerInheritedMethodRedirect(CONTAINER_SCREEN, "extractSlot", "(" + GUI + SLOT + "II)V", HELPER, "extractSlot",
                screen + GUI + SLOT + "II)V");
        t.registerInheritedMethodRedirect(CONTAINER_SCREEN, "getHoveredSlot", "(DD)" + SLOT, HELPER, "hoveredSlot",
                screen + "DD)" + SLOT);
        t.registerInheritedMethodRedirect(CONTAINER_SCREEN, "getTooltipFromContainerItem", "(" + STACK + ")Ljava/util/List;",
                HELPER, "tooltipFromContainerItem", screen + STACK + ")Ljava/util/List;");
        t.registerInheritedMethodRedirect(CONTAINER_SCREEN, "isHovering", "(" + SLOT + "DD)Z", CONTAINER_SLOTS, "isHovering",
                screen + SLOT + "DD)Z");
        String input = "Lnet/minecraft/world/inventory/ContainerInput;";
        t.registerInheritedMethodRedirect(CONTAINER_SCREEN, "slotClicked", "(" + SLOT + "II" + input + ")V", CONTAINER_SLOTS,
                "slotClicked", screen + SLOT + "II" + input + ")V");
        // Each slot widget holds its own item action now, where the screen kept a list of them.
        t.registerTypedFieldStaticBridge(CONTAINER_SCREEN, "itemSlotMouseActions", "Ljava/util/List;", CONTAINER_SLOTS,
                "itemSlotMouseActions", screen + ")Ljava/util/List;", null, null);
        registerOwnSlotHandling(t, screen);
    }

    // 26.4 adds the pause menu's disconnect button to the screen without keeping it in a field.
    private static void registerPauseScreen(RetromodTransformer t) {
        String pause = RebuiltApiClasses.ROOT + "minecraft/client/gui/screens/LegacyPauseScreen";
        RebuiltApiClasses.registerTree(t, pause);
        String button = "L" + COMPONENTS + "Button;";
        t.registerTypedFieldStaticBridge(SCREENS + "PauseScreen", "disconnectButton", button, pause, "disconnectButton",
                "(L" + SCREENS + "Screen;)" + button, null, null);
    }

    // A screen that handles its own slots, as Sophisticated Core's storage screens do, opened these 26.3 internals.
    private static void registerOwnSlotHandling(RetromodTransformer t, String screen) {
        t.registerInheritedMethodRedirect(CONTAINER_SCREEN, "onStopHovering", "(" + SLOT + ")V", CONTAINER_SLOTS,
                "onStopHovering", screen + SLOT + ")V");
        String event = "Lnet/minecraft/client/input/MouseButtonEvent;";
        t.registerInheritedMethodRedirect(CONTAINER_SCREEN, "checkHotbarMouseClicked", "(" + event + ")V", CONTAINER_SLOTS,
                "checkHotbarMouseClicked", screen + event + ")V");
        // 26.4 keeps the last clicked widget to itself, so the old double-click slot is the screen's own to keep.
        t.registerTypedFieldStaticBridge(CONTAINER_SCREEN, "lastClickSlot", SLOT, CONTAINER_SLOTS, "lastClickSlot",
                screen + ")" + SLOT, "setLastClickSlot", screen + SLOT + ")V");
        // The quick craft flag became private, behind a private getter and setter.
        t.registerTypedFieldStaticBridge(CONTAINER_SCREEN, "isQuickCrafting", "Z", CONTAINER_SLOTS, "isQuickCrafting",
                screen + ")Z", "setQuickCrafting", screen + "Z)V");
    }

    // 26.4's private draws take a GuiPipeline, and its private tooltip counts title lines instead of flagging one.
    private static void registerPrivateDraws(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, PRIVATE_DRAWS);
        String pipeline = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;";
        String receiver = "(L" + EXTRACTOR + ";";
        for (String[] draw : PRIVATE_DRAWS_26_3) {
            // A call compiled against 26.3 names the moved pipeline class; after the move back it names the restored one.
            for (String old : new String[] {"Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;", pipeline}) {
                t.registerMethodRedirect(EXTRACTOR, draw[0], "(" + old + draw[1] + ")V", PRIVATE_DRAWS, draw[0],
                        receiver + pipeline + draw[1] + ")V", true);
            }
        }
        // The deferred elements read the mouse and tick from the extractor.
        t.registerArgDropMethodRedirect(EXTRACTOR, "extractDeferredElements", "(IIF)V", EXTRACTOR, "extractDeferredElements", "()V");
        String tooltip = "Lnet/minecraft/client/gui/Font;Ljava/util/List;II"
                + "Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;" + ID + "ZZ";
        t.registerMethodRedirect(EXTRACTOR, "setTooltipForNextFrameInternal", "(" + tooltip + ")V", PRIVATE_DRAWS,
                "setTooltipForNextFrameInternal", receiver + tooltip + ")V", true);
    }

    // Constructors 26.4 gave an argument: a layout's scrollbar settings, a sound list's subtitle, a tab button's title.
    private static void registerConstructors(RetromodTransformer t) {
        String layout = "(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/gui/layouts/Layout;IL" + SCROLLABLE + "$ReserveStrategy;";
        t.registerConstructorRedirect(SCROLLABLE, layout + ")V", HELPER, "scrollableLayout", layout + ")L" + SCROLLABLE + ";");
        t.registerSuperConstructorAdapter(SCROLLABLE, layout + ")V", "(Lnet/minecraft/client/Minecraft;"
                + "Lnet/minecraft/client/gui/layouts/Layout;IL" + SCROLL_AREA + "$ScrollbarSettings;IL" + SCROLLABLE
                + "$ReserveStrategy;Lnet/minecraft/client/gui/narration/GroupNarration;)V", LegacyOldScreens264::scrollDefaults);
        t.registerConstructorRedirect(SOUND_EVENTS, "(" + ID + "Ljava/lang/String;)V", HELPER, "weighedSoundEvents",
                "(" + ID + "Ljava/lang/String;)L" + SOUND_EVENTS + ";");
        String oldTab = "(" + TAB_MANAGER + TAB + "II)V";
        for (String button : TAB_BUTTONS) {
            t.registerSuperConstructorAdapter(button, oldTab, "(" + TAB_MANAGER + TAB + "II" + COMPONENT + ")V",
                    LegacyOldScreens264::tabTitle);
        }
        // TabButton is abstract on both hosts, so only the menu tab button is ever built with new.
        t.registerConstructorRedirect(MENU_TAB_BUTTON, oldTab, HELPER, "menuTabButton",
                "(" + TAB_MANAGER + TAB + "II)L" + MENU_TAB_BUTTON + ";");
    }

    // [.., minecraft, layout, height, strategy] -> the 26.4 constructor's own defaults around the strategy.
    static void scrollDefaults(MethodVisitor mv) {
        int spill = RetromodTransformer.CONSTRUCTOR_ARG_SPILL_SLOT + 40;
        mv.visitVarInsn(ASTORE, spill);
        mv.visitIntInsn(BIPUSH, 10);
        mv.visitMethodInsn(INVOKESTATIC, SCROLL_AREA, "defaultSettings", "(I)L" + SCROLL_AREA + "$ScrollbarSettings;", false);
        mv.visitInsn(ICONST_4);
        mv.visitVarInsn(ALOAD, spill);
        mv.visitInsn(ACONST_NULL);
    }

    // [.., manager, tab, width, height] -> [.., manager, tab, width, height, the tab's title as the old button read it].
    static void tabTitle(MethodVisitor mv) {
        int spill = RetromodTransformer.CONSTRUCTOR_ARG_SPILL_SLOT + 40;
        mv.visitVarInsn(ISTORE, spill + 1);
        mv.visitVarInsn(ISTORE, spill);
        mv.visitInsn(DUP);
        mv.visitMethodInsn(INVOKESTATIC, LegacyTabTitle264Adapter.TABS, "title", "(" + TAB + ")" + COMPONENT, false);
        mv.visitVarInsn(ASTORE, spill + 2);
        mv.visitVarInsn(ILOAD, spill);
        mv.visitVarInsn(ILOAD, spill + 1);
        mv.visitVarInsn(ALOAD, spill + 2);
    }

    // A cycle button took its message and its name; 26.4 takes the name and builds the message from it and the value.
    private static void registerCycleButtonConstructor(RetromodTransformer t) {
        String components = "net/minecraft/client/gui/components/";
        String abstractCycle = components + "AbstractCycleButton";
        String comp = "Lnet/minecraft/network/chat/Component;";
        String tail = "Ljava/util/function/Function;Ljava/util/function/Function;L" + abstractCycle + "$OnValueChange;"
                + "Lnet/minecraft/client/OptionInstance$TooltipSupplier;L" + components + "CycleButton$DisplayState;L"
                + components + "CycleButton$SpriteSupplier;";
        String afterName = "ILjava/lang/Object;Ljava/util/function/Supplier;L" + abstractCycle + "$ValueListSupplier;" + tail;
        String newDesc = "(IIII" + comp + afterName + ")V";
        String oldDesc = "(IIII" + comp + comp + afterName + ")V";
        // A call compiled against 26.3 names the old callback and value list types until the class moves rewrite them.
        String unmoved = oldDesc.replace(abstractCycle + "$", components + "CycleButton$");
        for (String old : new String[] {oldDesc, unmoved}) {
            t.registerSuperConstructorAdapter(components + "CycleButton", old, newDesc, LegacyOldScreens264::dropMessage);
        }
    }

    // [.., message, name, index, value, eight more] -> [.., name, index, value, eight more]: spill above the message,
    // drop it, and load the rest back.
    static void dropMessage(MethodVisitor mv) {
        int base = RetromodTransformer.CONSTRUCTOR_ARG_SPILL_SLOT + 40;
        // name, index, value, the default supplier, the values, two functions, the callback, the tooltip, state, sprite.
        int[] loads = {ALOAD, ILOAD, ALOAD, ALOAD, ALOAD, ALOAD, ALOAD, ALOAD, ALOAD, ALOAD, ALOAD};
        for (int i = loads.length - 1; i >= 0; i--) {
            mv.visitVarInsn(loads[i] == ILOAD ? ISTORE : ASTORE, base + i);
        }
        mv.visitInsn(POP);
        for (int i = 0; i < loads.length; i++) {
            mv.visitVarInsn(loads[i], base + i);
        }
    }

    private static void registerInventoryScreen(RetromodTransformer t) {
        // The entity preview moved to the portrait widget, which takes the mouse from the extractor.
        String oldPreview = "(" + GUI + "IIIIIFFFLnet/minecraft/world/entity/LivingEntity;)V";
        t.registerMethodRedirect(INVENTORY_SCREEN, "extractEntityInInventoryFollowsMouse", oldPreview, HELPER,
                "extractEntityInInventoryFollowsMouse", oldPreview);
        // The screen stopped keeping the last mouse position; the scaled position is what it kept. The portrait
        // reads the live mouse, so a write, as Curios makes to a new screen, has nothing left to set.
        for (String axis : new String[] {"xMouse", "yMouse"}) {
            t.registerTypedFieldStaticBridge(INVENTORY_SCREEN, axis, "F", HELPER, axis, "(L" + INVENTORY_SCREEN + ";)F",
                    "ignoreMouse", "(L" + INVENTORY_SCREEN + ";F)V");
        }
    }

    /** The bodies of the redirects above. */
    static byte[] generateHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(V17, ACC_PUBLIC | ACC_FINAL | ACC_SUPER, HELPER, null, "java/lang/Object", null);
        for (String[] id : IDENTIFIERS) {
            MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, id[2], "()" + ID, null, null);
            mv.visitCode();
            mv.visitLdcInsn(id[3]);
            mv.visitMethodInsn(INVOKESTATIC, "net/minecraft/resources/Identifier", "withDefaultNamespace",
                    "(Ljava/lang/String;)" + ID, false);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        generatePreview(cw);
        generateContainerCalls(cw);
        generateConstructors(cw);
        generateMouse(cw, "xMouse", "getScaledXPos");
        generateMouse(cw, "yMouse", "getScaledYPos");
        MethodVisitor ignore = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "ignoreMouse", "(L" + INVENTORY_SCREEN + ";F)V", null, null);
        ignore.visitCode();
        ignore.visitInsn(RETURN);
        ignore.visitMaxs(0, 0);
        ignore.visitEnd();
        // new ServerAddress(host, port, QueryProperties.EMPTY)
        MethodVisitor address = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "serverAddress",
                "(Ljava/lang/String;I)L" + SERVER_ADDRESS + ";", null, null);
        address.visitCode();
        address.visitTypeInsn(NEW, SERVER_ADDRESS);
        address.visitInsn(DUP);
        address.visitVarInsn(ALOAD, 0);
        address.visitVarInsn(ILOAD, 1);
        address.visitFieldInsn(GETSTATIC, QUERY, "EMPTY", "L" + QUERY + ";");
        address.visitMethodInsn(INVOKESPECIAL, SERVER_ADDRESS, "<init>", "(Ljava/lang/String;IL" + QUERY + ";)V", false);
        address.visitInsn(ARETURN);
        address.visitMaxs(0, 0);
        address.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void generateConstructors(ClassWriter cw) {
        String layout = "(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/gui/layouts/Layout;IL" + SCROLLABLE + "$ReserveStrategy;";
        MethodVisitor scroll = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "scrollableLayout", layout + ")L" + SCROLLABLE + ";", null, null);
        scroll.visitCode();
        scroll.visitTypeInsn(NEW, SCROLLABLE);
        scroll.visitInsn(DUP);
        scroll.visitVarInsn(ALOAD, 0);
        scroll.visitVarInsn(ALOAD, 1);
        scroll.visitVarInsn(ILOAD, 2);
        scroll.visitVarInsn(ALOAD, 3);
        scrollDefaults(scroll);
        scroll.visitMethodInsn(INVOKESPECIAL, SCROLLABLE, "<init>", "(Lnet/minecraft/client/Minecraft;"
                + "Lnet/minecraft/client/gui/layouts/Layout;IL" + SCROLL_AREA + "$ScrollbarSettings;IL" + SCROLLABLE
                + "$ReserveStrategy;Lnet/minecraft/client/gui/narration/GroupNarration;)V", false);
        scroll.visitInsn(ARETURN);
        scroll.visitMaxs(0, 0);
        scroll.visitEnd();
        // new WeighedSoundEvents(location, subtitleKey): 26.3 translated the key, as 26.4's caller now does first.
        MethodVisitor sounds = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "weighedSoundEvents",
                "(" + ID + "Ljava/lang/String;)L" + SOUND_EVENTS + ";", null, null);
        sounds.visitCode();
        sounds.visitTypeInsn(NEW, SOUND_EVENTS);
        sounds.visitInsn(DUP);
        sounds.visitVarInsn(ALOAD, 1);
        sounds.visitMethodInsn(INVOKESTATIC, HELPER, "subtitle", "(Ljava/lang/String;)" + COMPONENT, false);
        sounds.visitMethodInsn(INVOKESPECIAL, SOUND_EVENTS, "<init>", "(" + COMPONENT + ")V", false);
        sounds.visitInsn(ARETURN);
        sounds.visitMaxs(0, 0);
        sounds.visitEnd();
        MethodVisitor subtitle = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "subtitle", "(Ljava/lang/String;)" + COMPONENT, null, null);
        subtitle.visitCode();
        Label none = new Label();
        subtitle.visitVarInsn(ALOAD, 0);
        subtitle.visitJumpInsn(IFNULL, none);
        subtitle.visitVarInsn(ALOAD, 0);
        subtitle.visitMethodInsn(INVOKESTATIC, "net/minecraft/network/chat/Component", "translatable",
                "(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;", true);
        subtitle.visitInsn(ARETURN);
        subtitle.visitLabel(none);
        subtitle.visitFrame(F_SAME, 0, null, 0, null);
        subtitle.visitInsn(ACONST_NULL);
        subtitle.visitInsn(ARETURN);
        subtitle.visitMaxs(0, 0);
        subtitle.visitEnd();
        // new MenuTabButton(manager, tab, width, height) with the title the old button read from its tab.
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "menuTabButton",
                "(" + TAB_MANAGER + TAB + "II)L" + MENU_TAB_BUTTON + ";", null, null);
        mv.visitCode();
        mv.visitTypeInsn(NEW, MENU_TAB_BUTTON);
        mv.visitInsn(DUP);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ILOAD, 2);
        mv.visitVarInsn(ILOAD, 3);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESTATIC, LegacyTabTitle264Adapter.TABS, "title", "(" + TAB + ")" + COMPONENT, false);
        mv.visitMethodInsn(INVOKESPECIAL, MENU_TAB_BUTTON, "<init>", "(" + TAB_MANAGER + TAB + "II" + COMPONENT + ")V", false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void generateContainerCalls(ClassWriter cw) {
        String screen = "(L" + CONTAINER_SCREEN + ";";
        MethodVisitor tooltip = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "extractTooltip", screen + GUI + "II)V", null, null);
        tooltip.visitCode();
        tooltip.visitInsn(RETURN);
        tooltip.visitMaxs(0, 0);
        tooltip.visitEnd();
        // extractSlot(g, slot, x, y): the slot's item and its count at the slot, as 26.3 drew a filled slot.
        MethodVisitor slot = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "extractSlot", screen + GUI + SLOT + "II)V", null, null);
        slot.visitCode();
        String slotClass = "net/minecraft/world/inventory/Slot";
        slot.visitVarInsn(ALOAD, 2);
        slot.visitMethodInsn(INVOKEVIRTUAL, slotClass, "getItem", "()" + STACK, false);
        slot.visitVarInsn(ASTORE, 5);
        slot.visitVarInsn(ALOAD, 1);
        slot.visitVarInsn(ALOAD, 5);
        slot.visitVarInsn(ALOAD, 2);
        slot.visitFieldInsn(GETFIELD, slotClass, "x", "I");
        slot.visitVarInsn(ALOAD, 2);
        slot.visitFieldInsn(GETFIELD, slotClass, "y", "I");
        slot.visitMethodInsn(INVOKEVIRTUAL, EXTRACTOR, "item", "(" + STACK + "II)V", false);
        slot.visitVarInsn(ALOAD, 1);
        slot.visitMethodInsn(INVOKESTATIC, "net/minecraft/client/Minecraft", "getInstance", "()Lnet/minecraft/client/Minecraft;", false);
        slot.visitFieldInsn(GETFIELD, "net/minecraft/client/Minecraft", "font", "Lnet/minecraft/client/gui/Font;");
        slot.visitVarInsn(ALOAD, 5);
        slot.visitVarInsn(ALOAD, 2);
        slot.visitFieldInsn(GETFIELD, slotClass, "x", "I");
        slot.visitVarInsn(ALOAD, 2);
        slot.visitFieldInsn(GETFIELD, slotClass, "y", "I");
        slot.visitMethodInsn(INVOKEVIRTUAL, EXTRACTOR, "itemDecorations", "(Lnet/minecraft/client/gui/Font;" + STACK + "II)V", false);
        slot.visitInsn(RETURN);
        slot.visitMaxs(0, 0);
        slot.visitEnd();
        // getHoveredSlot(x, y): 26.4 keeps the hovered slot widget for the mouse; callers passed the mouse.
        MethodVisitor hovered = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "hoveredSlot", screen + "DD)" + SLOT, null, null);
        hovered.visitCode();
        hovered.visitVarInsn(ALOAD, 0);
        hovered.visitMethodInsn(INVOKESTATIC, HOVERED_SLOT, "hoveredSlot", screen + ")" + SLOT, false);
        hovered.visitInsn(ARETURN);
        hovered.visitMaxs(0, 0);
        hovered.visitEnd();
        // getTooltipFromContainerItem(stack): 26.3's own body, the screen's tooltip for the stack.
        MethodVisitor lines = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "tooltipFromContainerItem",
                screen + STACK + ")Ljava/util/List;", null, null);
        lines.visitCode();
        lines.visitMethodInsn(INVOKESTATIC, "net/minecraft/client/Minecraft", "getInstance", "()Lnet/minecraft/client/Minecraft;", false);
        lines.visitVarInsn(ALOAD, 1);
        lines.visitMethodInsn(INVOKESTATIC, SCREENS + "Screen", "getTooltipFromItem",
                "(Lnet/minecraft/client/Minecraft;" + STACK + ")Ljava/util/List;", false);
        lines.visitInsn(ARETURN);
        lines.visitMaxs(0, 0);
        lines.visitEnd();
    }

    // extractEntityInInventoryFollowsMouse(g, x0, y0, x1, y1, size, yOffset, mouseX, mouseY, entity):
    // the portrait takes the size as its scale and reads the mouse from the extractor.
    private static void generatePreview(ClassWriter cw) {
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, "extractEntityInInventoryFollowsMouse",
                "(" + GUI + "IIIIIFFFLnet/minecraft/world/entity/LivingEntity;)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        for (int bound = 1; bound <= 4; bound++) mv.visitVarInsn(ILOAD, bound);
        mv.visitVarInsn(ILOAD, 5);
        mv.visitInsn(I2F);
        mv.visitVarInsn(FLOAD, 6);
        mv.visitVarInsn(ALOAD, 9);
        mv.visitMethodInsn(INVOKESTATIC, PORTRAIT, "extractEntityInInventoryFollowsMouse",
                "(" + GUI + "IIIIFFLnet/minecraft/world/entity/Entity;)V", false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    // screen.xMouse as (float) minecraft.mouseHandler.getScaledXPos(minecraft.getWindow()).
    private static void generateMouse(ClassWriter cw, String name, String scaled) {
        String minecraft = "net/minecraft/client/Minecraft";
        MethodVisitor mv = cw.visitMethod(ACC_PUBLIC | ACC_STATIC, name, "(L" + INVENTORY_SCREEN + ";)F", null, null);
        mv.visitCode();
        mv.visitMethodInsn(INVOKESTATIC, minecraft, "getInstance", "()L" + minecraft + ";", false);
        mv.visitInsn(DUP);
        mv.visitFieldInsn(GETFIELD, minecraft, "mouseHandler", "Lnet/minecraft/client/MouseHandler;");
        mv.visitInsn(SWAP);
        mv.visitMethodInsn(INVOKEVIRTUAL, minecraft, "getWindow", "()Lcom/mojang/blaze3d/platform/Window;", false);
        mv.visitMethodInsn(INVOKEVIRTUAL, "net/minecraft/client/MouseHandler", scaled,
                "(Lcom/mojang/blaze3d/platform/Window;)D", false);
        mv.visitInsn(D2F);
        mv.visitInsn(FRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }
}
