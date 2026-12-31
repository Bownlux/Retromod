/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.fabric.Fabric_26_2_to_26_3;
import com.retromod.shim.fabric.Fabric_26_3_to_26_4;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Client GUI members 26.3 mods call that 26.4 removed or reshaped: text fields, signs, merchants, tabs, lists, debug, sound. */
class ClientGui264Test {

    private static final String GUI = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
    private static final String EXTRACTOR = "net/minecraft/client/gui/GuiGraphicsExtractor";
    private static final String SCREENS = "net/minecraft/client/gui/screens/";
    private static final String COMPONENTS = "net/minecraft/client/gui/components/";
    private static final String TEXT_FIELD = "net/minecraft/client/gui/font/TextFieldHelper";
    private static final String SIGN = SCREENS + "inventory/AbstractSignEditScreen";
    private static final String MERCHANT = SCREENS + "inventory/MerchantScreen";
    private static final String TRADE_BUTTON = MERCHANT + "$TradeOfferButton";
    private static final String COMPONENT = "Lnet/minecraft/network/chat/Component;";
    private static final String ENTRY = "Lnet/minecraft/client/gui/components/AbstractSelectionList$Entry;";
    private static final String OPTION = "net/minecraft/client/OptionInstance";
    private static final String LEVEL = "net/minecraft/client/multiplayer/ClientLevel";
    private static final String LEVEL_HEAD = "Lnet/minecraft/client/multiplayer/ClientPacketListener;L" + LEVEL + "$ClientLevelData;"
            + "Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/core/Holder;IILnet/minecraft/client/renderer/extract/LevelExtractor;";

    private static final String TAB_NAVIGATION_BAR = COMPONENTS + "tabs/TabNavigationBar";
    private static final String MENU_TAB_BAR = COMPONENTS + "tabs/MenuTabBar";
    private static final String TAB_MANAGER = "Lnet/minecraft/client/gui/components/tabs/TabManager;";
    private static final String OLD_BAR = "(I" + TAB_MANAGER + "Ljava/lang/Iterable;)V";
    private static final String BAR_263 = "(IIII" + TAB_MANAGER
            + "Lcom/google/common/collect/ImmutableList;Lcom/google/common/collect/ImmutableList;)V";

    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void reset() {
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = previousHost;
    }

    @Test
    void aModsOwnTextFieldUsesTheRebuiltHelper() {
        byte[] screen = staticClass("test/GraveScreen", cw -> staticMethod(cw, "field", "()L" + TEXT_FIELD + ";", mv -> {
            mv.visitTypeInsn(Opcodes.NEW, TEXT_FIELD);
            mv.visitInsn(Opcodes.DUP);
            for (int i = 0; i < 5; i++) mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, TEXT_FIELD, "<init>", "(Ljava/util/function/Supplier;Ljava/util/function/Consumer;"
                    + "Ljava/util/function/Supplier;Ljava/util/function/Consumer;Ljava/util/function/Predicate;)V", false);
            mv.visitInsn(Opcodes.DUP);
            mv.visitFieldInsn(Opcodes.GETSTATIC, TEXT_FIELD + "$CursorStep", "WORD", "L" + TEXT_FIELD + "$CursorStep;");
            mv.visitInsn(Opcodes.ICONST_M1);
            mv.visitInsn(Opcodes.SWAP);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TEXT_FIELD, "removeFromCursor", "(IL" + TEXT_FIELD + "$CursorStep;)V", false);
            mv.visitInsn(Opcodes.ARETURN);
        }));

        ClassNode node = read(host264().transformClass(screen, "test/GraveScreen.class"));
        MethodNode field = method(node, "field", "()L" + LegacyClientGui264.TEXT_FIELD + ";");

        assertTrue(news(field, LegacyClientGui264.TEXT_FIELD), "26.4 removed TextFieldHelper, so the mod builds the rebuilt one");
        assertTrue(reads(field, LegacyClientGui264.TEXT_FIELD + "$CursorStep", "WORD"));
        assertFalse(names(node, TEXT_FIELD), "nothing in the class names the removed helper");
        assertVerifies(node);
    }

    @Test
    void the263HostKeepsItsOwnTextFieldHelper() {
        byte[] screen = staticClass("test/GraveScreen", cw -> staticMethod(cw, "make", "()V", mv -> {
            mv.visitTypeInsn(Opcodes.NEW, TEXT_FIELD);
            mv.visitInsn(Opcodes.POP);
            mv.visitInsn(Opcodes.RETURN);
        }));

        ClassNode node = read(host263().transformClass(screen, "test/GraveScreen.class"));

        assertTrue(news(method(node, "make", "()V"), TEXT_FIELD), "26.3 still has the helper, so nothing is redirected there");
    }

    @Test
    void signLineFieldAndSetterReachTheFocusedLineBox() {
        String self = "(L" + SIGN + ";";
        byte[] functions = staticClass("test/ScreenFunctions", cw -> {
            staticMethod(cw, "line", self + ")I", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, SIGN, "line", "I");
                mv.visitInsn(Opcodes.IRETURN);
            });
            staticMethod(cw, "setLine", self + "I)V", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ILOAD, 1);
                mv.visitFieldInsn(Opcodes.PUTFIELD, SIGN, "line", "I");
                mv.visitInsn(Opcodes.RETURN);
            });
            staticMethod(cw, "field", self + ")L" + TEXT_FIELD + ";", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, SIGN, "signField", "L" + TEXT_FIELD + ";");
                mv.visitInsn(Opcodes.ARETURN);
            });
            staticMethod(cw, "set", self + "Ljava/lang/String;)V", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SIGN, "setMessage", "(Ljava/lang/String;)V", false);
                mv.visitInsn(Opcodes.RETURN);
            });
        });

        ClassNode node = read(host264().transformClass(functions, "test/ScreenFunctions.class"));

        assertTrue(calls(method(node, "line", self + ")I"), LegacyClientGui264.SIGNS, "line"));
        assertTrue(calls(method(node, "setLine", self + "I)V"), LegacyClientGui264.SIGNS, "setLine"));
        assertTrue(calls(method(node, "field", self + ")L" + LegacyClientGui264.TEXT_FIELD + ";"), LegacyClientGui264.SIGNS, "signField"));
        assertTrue(calls(method(node, "set", self + "Ljava/lang/String;)V"), LegacyClientGui264.SIGNS, "setMessage"));
        assertVerifies(node);
    }

    @Test
    void merchantInternalsReachTheTradeList() {
        String self = "(L" + MERCHANT + ";";
        String buttons = "[L" + TRADE_BUTTON + ";";
        byte[] accessors = staticClass("test/InGameEx", cw -> {
            staticMethod(cw, "offset", self + ")I", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, MERCHANT, "scrollOff", "I");
                mv.visitInsn(Opcodes.IRETURN);
            });
            staticMethod(cw, "select", self + "I)V", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ILOAD, 1);
                mv.visitFieldInsn(Opcodes.PUTFIELD, MERCHANT, "shopItem", "I");
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, MERCHANT, "postButtonClick", "()V", false);
                mv.visitInsn(Opcodes.RETURN);
            });
            staticMethod(cw, "offers", self + ")" + buttons, mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, MERCHANT, "tradeOfferButtons", buttons);
                mv.visitInsn(Opcodes.ARETURN);
            });
            staticMethod(cw, "row", "(L" + TRADE_BUTTON + ";)I", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, TRADE_BUTTON, "index", "I");
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TRADE_BUTTON, "getIndex", "()I", false);
                mv.visitInsn(Opcodes.IADD);
                mv.visitInsn(Opcodes.IRETURN);
            });
        });

        ClassNode node = read(host264().transformClass(accessors, "test/InGameEx.class"));

        assertTrue(calls(method(node, "offset", self + ")I"), LegacyClientGui264.MERCHANTS, "scrollOff"));
        MethodNode select = method(node, "select", self + "I)V");
        assertTrue(calls(select, LegacyClientGui264.MERCHANTS, "setShopItem"), "a selection write keeps 26.4's selected index");
        assertTrue(calls(select, LegacyClientGui264.MERCHANTS, "postButtonClick"), "and posting it runs 26.4's selectTrade");
        assertTrue(calls(method(node, "offers", self + ")" + buttons), LegacyClientGui264.MERCHANTS, "tradeOfferButtons"));
        MethodNode row = method(node, "row", "(L" + TRADE_BUTTON + ";)I");
        assertFalse(reads(row, TRADE_BUTTON, "index"), "26.4's button keeps its offer, not its row");
        assertTrue(calls(row, LegacyClientGui264.MERCHANTS, "index"));
        assertVerifies(node);
    }

    @Test
    void anOldTabBarConstructorBuildsTabGroups() {
        String bar = COMPONENTS + "tabs/MenuTabBar";
        String manager = "Lnet/minecraft/client/gui/components/tabs/TabManager;";
        String list = "Lcom/google/common/collect/ImmutableList;";
        String oldDesc = "(IIII" + manager + list + list + ")V";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/ScrollableBar", null, bar, null);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + manager + list + list + ")V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        for (int i = 0; i < 4; i++) init.visitInsn(Opcodes.ICONST_0);
        for (int slot = 1; slot <= 3; slot++) init.visitVarInsn(Opcodes.ALOAD, slot);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, bar, "<init>", oldDesc, false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor make = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "make", "()L" + bar + ";", null, null);
        make.visitCode();
        make.visitTypeInsn(Opcodes.NEW, bar);
        make.visitInsn(Opcodes.DUP);
        for (int i = 0; i < 4; i++) make.visitInsn(Opcodes.ICONST_0);
        for (int i = 0; i < 3; i++) make.visitInsn(Opcodes.ACONST_NULL);
        make.visitMethodInsn(Opcodes.INVOKESPECIAL, bar, "<init>", oldDesc, false);
        make.visitInsn(Opcodes.ARETURN);
        make.visitMaxs(0, 0);
        make.visitEnd();
        cw.visitEnd();

        ClassNode node = read(host264().transformClass(cw.toByteArray(), "test/ScrollableBar.class"));
        MethodNode constructor = method(node, "<init>", "(" + manager + list + list + ")V");

        assertTrue(calls(constructor, LegacyClientGui264.TAB_BARS, "groups"), "the old lists become 26.4's tab groups");
        assertTrue(calls(constructor, bar, "<init>", "(IIII" + manager + "Ljava/util/Map;" + COMPONENT + ")V"));
        assertTrue(calls(method(node, "make", "()L" + bar + ";"), LegacyClientGui264.TAB_BARS, "menuTabBar"));
        assertVerifies(node);
    }

    @Test
    void aSubclassOf261sFullWidthTabBarBecomesAMenuTabBar() {
        RetromodTransformer t = host264();
        t.setModSourceVersion("26.1");

        ClassNode node = read(t.transformClass(oldTabBarSubclass("test/ScrollingBar"), "test/ScrollingBar.class"));
        MethodNode constructor = method(node, "<init>", OLD_BAR);

        assertEquals(MENU_TAB_BAR, node.superName, "26.4's menu tab bar sizes and centers its tabs, as 26.1's bar did");
        assertTrue(calls(constructor, LegacyClientGui264.TAB_BARS, "oldBarArguments"), "the width and tabs become 26.4's arguments");
        assertTrue(calls(constructor, MENU_TAB_BAR, "<init>", "(IIII" + TAB_MANAGER + "Ljava/util/Map;" + COMPONENT + ")V"));
        assertTrue(calls(method(node, "make", "()L" + TAB_NAVIGATION_BAR + ";"), LegacyClientGui264.TAB_BARS, "oldBar"));
        assertVerifies(node);
    }

    @Test
    void aTabBarSubclassStaysOnItsBaseUnlessItWasWrittenFor261sConstructor() {
        RetromodTransformer t = host264();
        t.setModSourceVersion("26.2");
        ClassNode newer = read(t.transformClass(oldTabBarSubclass("test/NewerBar"), "test/NewerBar.class"));
        assertEquals(TAB_NAVIGATION_BAR, newer.superName, "a mod built for 26.2 or later extends the live bar");

        // A mod that declares no version keeps the rebase only if it calls 26.1's constructor.
        t.setModSourceVersion(null);
        String live = "(IIIILnet/minecraft/client/gui/layouts/LinearLayout$Orientation;I" + TAB_MANAGER + "Ljava/util/Map;"
                + COMPONENT + ")V";
        ClassNode unknown = read(t.transformClass(tabBarSubclass("test/LiveBar", live), "test/LiveBar.class"));
        assertEquals(TAB_NAVIGATION_BAR, unknown.superName);
        assertTrue(calls(method(unknown, "<init>", live), TAB_NAVIGATION_BAR, "<init>", live));
    }

    @Test
    void aReadableHostMenuTabBarStillTakesA261Subclass() {
        RetromodTransformer t = host264();
        t.setModSourceVersion("26.1");
        makeHostMenuTabBarReadable(t);

        ClassNode node = read(t.transformClass(oldTabBarSubclass("test/ScrollingBar"), "test/ScrollingBar.class"));

        assertEquals(MENU_TAB_BAR, node.superName, "the old constructor comes from the registered adapter, not the host's bytes");
    }

    @Test
    void aVersionlessSubclassOf263sTabBarStaysOnItsBase() {
        RetromodTransformer t = host264();
        t.setModSourceVersion(null);

        // 26.3's bar constructor has the descriptor of 26.3's menu tab bar constructor, which the 26.4 step also rewrites.
        ClassNode node = read(t.transformClass(tabBarSubclass("test/Bar263", BAR_263), "test/Bar263.class"));
        makeHostMenuTabBarReadable(t);
        ClassNode inGame = read(t.transformClass(tabBarSubclass("test/InGameBar263", BAR_263), "test/InGameBar263.class"));

        assertEquals(TAB_NAVIGATION_BAR, node.superName, "only a call to 26.1's constructor moves a subclass onto the menu tab bar");
        assertTrue(calls(method(node, "<init>", BAR_263), TAB_NAVIGATION_BAR, "<init>", BAR_263));
        assertEquals(TAB_NAVIGATION_BAR, inGame.superName, "a readable host MenuTabBar does not change that");
    }

    @Test
    void anOldClientLevelDropsTheDebugFlagAndSeed() {
        String oldDesc = "(" + LEVEL_HEAD + "ZJI)V";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/FakeClientLevel", null, LEVEL, null);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        for (int i = 0; i < 4; i++) init.visitInsn(Opcodes.ACONST_NULL);
        init.visitInsn(Opcodes.ICONST_2);
        init.visitInsn(Opcodes.ICONST_2);
        init.visitInsn(Opcodes.ACONST_NULL);
        init.visitInsn(Opcodes.ICONST_1);
        init.visitInsn(Opcodes.LCONST_1);
        init.visitIntInsn(Opcodes.BIPUSH, 63);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, LEVEL, "<init>", oldDesc, false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();

        ClassNode node = read(host264().transformClass(cw.toByteArray(), "test/FakeClientLevel.class"));

        assertTrue(calls(method(node, "<init>", "()V"), LEVEL, "<init>", "(" + LEVEL_HEAD + "I)V"),
                "26.4's level takes the sea level right after the extractor");
        assertVerifies(node);
    }

    @Test
    void anOldSoundListSubclassPassesItsSubtitle() {
        String events = "net/minecraft/client/sounds/WeighedSoundEvents";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/SingleEvents", null, events, null);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitInsn(Opcodes.ACONST_NULL);
        init.visitLdcInsn("subtitles.test");
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, events, "<init>", "(Lnet/minecraft/resources/Identifier;Ljava/lang/String;)V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();

        ClassNode node = read(host264().transformClass(cw.toByteArray(), "test/SingleEvents.class"));
        MethodNode constructor = method(node, "<init>", "()V");

        assertTrue(calls(constructor, LegacyOldScreens264.HELPER, "subtitle"), "the key is translated, as 26.3 did");
        assertTrue(calls(constructor, events, "<init>", "(" + COMPONENT + ")V"));
        assertVerifies(node);
    }

    @Test
    void hudDebugSoundAndOptionCallsReachTheir264Forms() {
        String hud = "net/minecraft/client/gui/Hud";
        String tracker = "Lnet/minecraft/client/DeltaTracker;";
        String options = "net/minecraft/client/Options";
        byte[] calls = staticClass("test/OldClientCalls", cw -> {
            staticMethod(cw, "hud", "(L" + hud + ";" + GUI + tracker + ")V", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitVarInsn(Opcodes.ALOAD, 2);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, hud, "extractRenderState", "(" + GUI + tracker + ")V", false);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitVarInsn(Opcodes.ALOAD, 2);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, hud, "extractOverlayMessage", "(" + GUI + tracker + ")V", false);
                mv.visitInsn(Opcodes.RETURN);
            });
            staticMethod(cw, "sounds", "(Lnet/minecraft/client/sounds/SoundManager;)Ljava/lang/String;", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/client/sounds/SoundManager", "getChannelDebugString",
                        "()Ljava/lang/String;", false);
                mv.visitInsn(Opcodes.ARETURN);
            });
            staticMethod(cw, "entries", "()Ljava/util/Map;", mv -> {
                mv.visitFieldInsn(Opcodes.GETSTATIC, COMPONENTS + "debug/DebugScreenEntries", "ENTRIES_BY_ID", "Ljava/util/Map;");
                mv.visitInsn(Opcodes.ARETURN);
            });
            staticMethod(cw, "social", "(L" + options + ";)Lnet/minecraft/client/KeyMapping;", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitFieldInsn(Opcodes.GETFIELD, options, "keySocialInteractions", "Lnet/minecraft/client/KeyMapping;");
                mv.visitInsn(Opcodes.ARETURN);
            });
            staticMethod(cw, "presence", "(L" + SCREENS + "social/PresenceHandler;)V", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SCREENS + "social/PresenceHandler", "tryUpdatePresence", "()V", false);
                mv.visitInsn(Opcodes.RETURN);
            });
            staticMethod(cw, "pipeline", "(Lnet/minecraft/client/gui/font/TextRenderable;)Lcom/mojang/blaze3d/pipeline/RenderPipeline;",
                    mv -> {
                        mv.visitVarInsn(Opcodes.ALOAD, 0);
                        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "net/minecraft/client/gui/font/TextRenderable", "guiPipeline",
                                "()Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;", true);
                        mv.visitInsn(Opcodes.ARETURN);
                    });
        });

        ClassNode node = read(host264().transformClass(calls, "test/OldClientCalls.class"));

        MethodNode hudCalls = method(node, "hud", "(L" + hud + ";" + GUI + tracker + ")V");
        assertTrue(calls(hudCalls, hud, "extractRenderState", "(" + GUI + ")V"), "the HUD reads the frame's timing from the extractor");
        assertTrue(calls(hudCalls, LegacyClientGui264.PRIVATE_CALLS, "extractOverlayMessage"));
        assertTrue(calls(method(node, "sounds", "(Lnet/minecraft/client/sounds/SoundManager;)Ljava/lang/String;"),
                LegacyClientGui264.SOUND_DEBUG, "channelDebugString"));
        assertTrue(calls(method(node, "entries", "()Ljava/util/Map;"), LegacyClientGui264.DEBUG_ENTRIES, "entriesById"));
        assertTrue(reads(method(node, "social", "(L" + options + ";)Lnet/minecraft/client/KeyMapping;"), options, "keyOtherPlayers"),
                "the social key is 26.4's other players key, at the same place and default");
        assertFalse(calls(method(node, "presence", "(L" + SCREENS + "social/PresenceHandler;)V"), SCREENS + "social/PresenceHandler",
                "tryUpdatePresence"), "26.4 posts presence changes itself");
        assertTrue(calls(method(node, "pipeline", "(Lnet/minecraft/client/gui/font/TextRenderable;)Lcom/mojang/blaze3d/pipeline/RenderPipeline;"),
                Mc26_3To26_4CoreMoves.GUI_PIPELINES, "guiPipeline"), "the glyph's GUI pipeline is unwrapped to the old pipeline");
        assertVerifies(node);
    }

    @Test
    void optionValueSetsKeepTheirSetterAndBuildButtonsThroughTheHelper() {
        String cycle = OPTION + "$CycleableValueSet";
        String button = "(L" + OPTION + "$TooltipSupplier;Lnet/minecraft/client/Options;IIIL" + OPTION
                + "$ValueUpdateListener;)Ljava/util/function/Function;";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/StringConfig", null, "java/lang/Object",
                new String[] {cycle, OPTION + "$SliderableValueSet"});
        MethodVisitor create = cw.visitMethod(Opcodes.ACC_PUBLIC, "createButton", button, null, null);
        create.visitCode();
        // The unit has no jar to prove its own class's interfaces from, so the call names the interface.
        create.visitVarInsn(Opcodes.ALOAD, 0);
        create.visitMethodInsn(Opcodes.INVOKEINTERFACE, cycle, "valueSetter", "()L" + cycle + "$ValueSetter;", true);
        create.visitInsn(Opcodes.POP);
        create.visitVarInsn(Opcodes.ALOAD, 0);
        for (int slot = 1; slot <= 2; slot++) create.visitVarInsn(Opcodes.ALOAD, slot);
        for (int slot = 3; slot <= 5; slot++) create.visitVarInsn(Opcodes.ILOAD, slot);
        create.visitVarInsn(Opcodes.ALOAD, 6);
        create.visitMethodInsn(Opcodes.INVOKESPECIAL, OPTION + "$SliderableValueSet", "createButton", button, true);
        create.visitInsn(Opcodes.ARETURN);
        create.visitMaxs(0, 0);
        create.visitEnd();
        cw.visitEnd();

        byte[] transformed = host264().transformClass(cw.toByteArray(), "test/StringConfig.class");
        ClassNode node = read(LegacyClientGui264Adapter.apply(transformed));
        MethodNode own = method(node, "createButton", button);

        assertTrue(calls(own, LegacyClientGui264.VALUE_SETS, "valueSetter"), "26.3's default setter comes from the helper");
        assertTrue(calls(own, LegacyClientGui264.VALUE_SETS, "superCreateButton"),
                "the super call builds 26.4's button and does not run this override again");
        assertTrue(calls(method(node, "buttonFactory", "()L" + OPTION + "$ButtonFactory;"), LegacyClientGui264.VALUE_SETS,
                "buttonFactory"), "26.4 asks every value set for a button factory");
        assertVerifies(node);
    }

    @Test
    void oldListItemAndEntryDrawsGet264FormsAndCallsDropTheMouse() {
        String list = COMPONENTS + "ObjectSelectionList";
        String oldItem = "(" + GUI + "IIF" + ENTRY + ")V";
        String oldContent = "(" + GUI + "IIZF)V";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/Waypoints", null, list, null);
        MethodVisitor item = cw.visitMethod(Opcodes.ACC_PROTECTED, "extractItem", oldItem, null, null);
        item.visitCode();
        item.visitVarInsn(Opcodes.ALOAD, 0);
        item.visitVarInsn(Opcodes.ALOAD, 1);
        item.visitVarInsn(Opcodes.ILOAD, 2);
        item.visitVarInsn(Opcodes.ILOAD, 3);
        item.visitVarInsn(Opcodes.FLOAD, 4);
        item.visitVarInsn(Opcodes.ALOAD, 5);
        item.visitMethodInsn(Opcodes.INVOKESPECIAL, list, "extractItem", oldItem, false);
        // An entry the list draws itself, as JourneyMap's option list does.
        item.visitVarInsn(Opcodes.ALOAD, 5);
        item.visitVarInsn(Opcodes.ALOAD, 1);
        item.visitVarInsn(Opcodes.ILOAD, 2);
        item.visitVarInsn(Opcodes.ILOAD, 3);
        item.visitInsn(Opcodes.ICONST_1);
        item.visitVarInsn(Opcodes.FLOAD, 4);
        item.visitMethodInsn(Opcodes.INVOKEVIRTUAL, COMPONENTS + "AbstractSelectionList$Entry", "extractContent", oldContent, false);
        item.visitInsn(Opcodes.RETURN);
        item.visitMaxs(0, 0);
        item.visitEnd();
        cw.visitEnd();
        byte[] entry = entryClass(oldContent);

        ClassNode node = read(LegacyGuiExtract264Adapter.apply(cw.toByteArray()));
        MethodNode old = method(node, "extractItem", oldItem);

        assertTrue(calls(old, list, "extractItem", "(" + GUI + ENTRY + ")V"), "the super call reaches 26.4's item draw");
        assertTrue(calls(old, COMPONENTS + "AbstractSelectionList$Entry", "extractContent", "(" + GUI + "Z)V"));
        MethodNode bridge = method(node, "extractItem", "(" + GUI + ENTRY + ")V");
        assertTrue(calls(bridge, "test/Waypoints", "extractItem", oldItem), "26.4 calls the new form, which runs the old override");
        assertTrue(calls(bridge, EXTRACTOR, "mouseX"), "with the mouse the extractor holds");
        assertVerifies(node);
        ClassNode adaptedEntry = read(LegacyGuiExtract264Adapter.apply(entry));
        MethodNode content = method(adaptedEntry, "extractContent", "(" + GUI + "Z)V");
        assertTrue(calls(content, "test/OptionEntry", "extractContent", oldContent),
                "an old entry answers 26.4's abstract content draw instead of failing with AbstractMethodError");
        assertTrue(calls(content, EXTRACTOR, "partialTicks"));
        assertVerifies(adaptedEntry);
    }

    @Test
    void oldGlyphsAndExtractorSubclassesGetTheir264Members() {
        String glyph = "test/SkullSprite";
        String oldPipeline = "()Lcom/mojang/blaze3d/pipeline/RenderPipeline;";
        ClassWriter sprite = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        sprite.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, glyph, null, "java/lang/Object",
                new String[] {"net/minecraft/client/gui/font/PlainTextRenderable"});
        MethodVisitor pipeline = sprite.visitMethod(Opcodes.ACC_PUBLIC, "guiPipeline", oldPipeline, null, null);
        pipeline.visitCode();
        pipeline.visitInsn(Opcodes.ACONST_NULL);
        pipeline.visitInsn(Opcodes.ARETURN);
        pipeline.visitMaxs(0, 0);
        pipeline.visitEnd();
        sprite.visitEnd();

        ClassNode adaptedGlyph = read(LegacyClientGui264Adapter.apply(sprite.toByteArray()));
        MethodNode bridge = method(adaptedGlyph, "guiPipeline", "()Lnet/minecraft/client/gui/GuiPipeline;");
        assertTrue(calls(bridge, glyph, "guiPipeline", oldPipeline), "26.4's text drawing gets the glyph's own pipeline");
        assertTrue(calls(bridge, Mc26_3To26_4CoreMoves.GUI_PIPELINES, "of"));
        assertVerifies(adaptedGlyph);

        String stack = "Lorg/joml/Matrix3x2fStack;";
        String state = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;";
        String oldInit = "(Lnet/minecraft/client/Minecraft;" + stack + state + "II)V";
        ClassWriter context = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        context.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/GuiContext", null, EXTRACTOR, null);
        MethodVisitor init = context.visitMethod(Opcodes.ACC_PUBLIC, "<init>", oldInit, null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitVarInsn(Opcodes.ALOAD, 2);
        init.visitVarInsn(Opcodes.ALOAD, 3);
        init.visitVarInsn(Opcodes.ILOAD, 4);
        init.visitVarInsn(Opcodes.ILOAD, 5);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, EXTRACTOR, "<init>", oldInit, false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        context.visitEnd();

        ClassNode adaptedContext = read(LegacyClientGui264Adapter.apply(context.toByteArray()));
        MethodNode constructor = method(adaptedContext, "<init>", oldInit);
        assertTrue(calls(constructor, EXTRACTOR, "<init>", "(Lnet/minecraft/client/Minecraft;" + state + "II)V"),
                "26.4 keeps only the public constructor");
        assertTrue(calls(constructor, LegacyClientGui264.EXTRACTORS, "stashPose"));
        assertTrue(calls(constructor, LegacyClientGui264.EXTRACTORS, "claimPose"), "the subclass still draws through its pose");
        assertVerifies(adaptedContext);
    }

    @Test
    void socialEntryNamesAndScrollbarDrawsReachTheir264Forms() {
        String entry = SCREENS + "social/PlayerEntry";
        String list = COMPONENTS + "ContainerObjectSelectionList";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/BackupList", null, list, null);
        MethodVisitor bar = cw.visitMethod(Opcodes.ACC_PROTECTED, "extractScrollbar", "(" + GUI + "II)V", null, null);
        bar.visitCode();
        bar.visitVarInsn(Opcodes.ALOAD, 0);
        bar.visitVarInsn(Opcodes.ALOAD, 1);
        bar.visitVarInsn(Opcodes.ILOAD, 2);
        bar.visitVarInsn(Opcodes.ILOAD, 3);
        bar.visitMethodInsn(Opcodes.INVOKESPECIAL, list, "extractScrollbar", "(" + GUI + "II)V", false);
        bar.visitInsn(Opcodes.RETURN);
        bar.visitMaxs(0, 0);
        bar.visitEnd();
        MethodVisitor name = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "name", "(L" + entry + ";)Ljava/lang/String;",
                null, null);
        name.visitCode();
        name.visitVarInsn(Opcodes.ALOAD, 0);
        name.visitMethodInsn(Opcodes.INVOKEVIRTUAL, entry, "getPlayerName", "()Ljava/lang/String;", false);
        name.visitInsn(Opcodes.ARETURN);
        name.visitMaxs(0, 0);
        name.visitEnd();
        cw.visitEnd();

        ClassNode node = read(host264().transformClass(cw.toByteArray(), "test/BackupList.class"));

        assertTrue(calls(method(node, "name", "(L" + entry + ";)Ljava/lang/String;"), entry, "playerName"),
                "26.4's social entry is a friends entry whose getter dropped the get prefix");
        assertTrue(calls(method(node, "extractScrollbar", "(" + GUI + "II)V"), list, "extractScrollbar", "(" + GUI + ")V"));
        assertTrue(calls(method(node, "extractScrollbar", "(" + GUI + ")V"), "test/BackupList", "extractScrollbar", "(" + GUI + "II)V"),
                "26.4 draws the scrollbar through the new form, which runs the old override");
        assertVerifies(node);
    }

    @Test
    void recipeBookAndListNarrationCallsReachTheHelpers() {
        String book = SCREENS + "recipebook/RecipeBookComponent";
        String page = SCREENS + "recipebook/RecipeBookPage";
        String slot = "Lnet/minecraft/world/inventory/Slot;";
        byte[] screen = staticClass("test/StarterKitScreen", cw -> {
            staticMethod(cw, "click", "(L" + book + ";" + slot + ")I", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitVarInsn(Opcodes.ALOAD, 1);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, book, "slotClicked", "(" + slot + ")V", false);
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitIntInsn(Opcodes.SIPUSH, 400);
                mv.visitIntInsn(Opcodes.SIPUSH, 176);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, book, "updateScreenPosition", "(II)I", false);
                mv.visitInsn(Opcodes.IRETURN);
            });
            staticMethod(cw, "last", "(L" + page + ";)Ljava/lang/Object;", mv -> {
                mv.visitVarInsn(Opcodes.ALOAD, 0);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, page, "getLastClickedRecipe",
                        "()Lnet/minecraft/world/item/crafting/display/RecipeDisplayId;", false);
                mv.visitInsn(Opcodes.ARETURN);
            });
        });

        ClassNode node = read(host264().transformClass(screen, "test/StarterKitScreen.class"));

        MethodNode click = method(node, "click", "(L" + book + ";" + slot + ")I");
        assertTrue(calls(click, LegacyClientGui264.RECIPE_CALLS, "slotClicked"), "the click reaches the slot's widget");
        assertTrue(calls(click, LegacyClientGui264.RECIPE_CALLS, "updateScreenPosition"));
        assertTrue(calls(method(node, "last", "(L" + page + ";)Ljava/lang/Object;"), LegacyClientGui264.RECIPE_CALLS,
                "getLastClickedRecipe"));
        assertVerifies(node);
    }

    // An entry that implements only 26.3's content draw.
    private static byte[] entryClass(String oldContent) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/OptionEntry", null, COMPONENTS + "ObjectSelectionList$Entry", null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "extractContent", oldContent, null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** A subclass of 26.1's tab bar, as YetAnotherConfigLib wrote its scrolling bar, and a factory that builds 26.1's bar. */
    private static byte[] oldTabBarSubclass(String name) {
        return tabBarSubclass(name, OLD_BAR);
    }

    private static byte[] tabBarSubclass(String name, String superDesc) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, TAB_NAVIGATION_BAR, null);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", superDesc, null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        int slot = 1;
        for (org.objectweb.asm.Type argument : org.objectweb.asm.Type.getArgumentTypes(superDesc)) {
            init.visitVarInsn(argument.getOpcode(Opcodes.ILOAD), slot);
            slot += argument.getSize();
        }
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, TAB_NAVIGATION_BAR, "<init>", superDesc, false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        MethodVisitor make = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "make", "()L" + TAB_NAVIGATION_BAR + ";", null, null);
        make.visitCode();
        make.visitTypeInsn(Opcodes.NEW, TAB_NAVIGATION_BAR);
        make.visitInsn(Opcodes.DUP);
        make.visitInsn(Opcodes.ICONST_0);
        make.visitInsn(Opcodes.ACONST_NULL);
        make.visitInsn(Opcodes.ACONST_NULL);
        make.visitMethodInsn(Opcodes.INVOKESPECIAL, TAB_NAVIGATION_BAR, "<init>", OLD_BAR, false);
        make.visitInsn(Opcodes.ARETURN);
        make.visitMaxs(0, 0);
        make.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // In the game Retromod can read the host's MenuTabBar, which declares only 26.4's constructor.
    private static void makeHostMenuTabBarReadable(RetromodTransformer t) {
        ClassWriter host = new ClassWriter(0);
        host.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, MENU_TAB_BAR, null, TAB_NAVIGATION_BAR, null);
        host.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(IIII" + TAB_MANAGER + "Ljava/util/Map;" + COMPONENT + ")V", null, null)
                .visitEnd();
        host.visitEnd();
        t.registerSyntheticClass(MENU_TAB_BAR, host.toByteArray());
    }

    private static RetromodTransformer host264() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        new Fabric_26_3_to_26_4().registerRedirects(t);
        return t;
    }

    private static RetromodTransformer host263() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        new Fabric_26_2_to_26_3().registerRedirects(t);
        return t;
    }

    private static byte[] staticClass(String name, Consumer<ClassWriter> methods) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        methods.accept(cw);
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void staticMethod(ClassWriter cw, String name, String desc, Consumer<MethodVisitor> body) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, name, desc, null, null);
        mv.visitCode();
        body.accept(mv);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    // The basic verifier checks stack and local shapes without loading Minecraft classes.
    private static void assertVerifies(ClassNode node) {
        for (MethodNode method : node.methods) {
            try {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            } catch (AnalyzerException e) {
                throw new AssertionError(node.name + "." + method.name + method.desc + ": " + e.getMessage(), e);
            }
        }
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name, String desc) {
        MethodNode found = node.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElse(null);
        assertNotNull(found, name + desc + " is missing from " + node.name);
        return found;
    }

    private static boolean calls(MethodNode method, String owner, String name) {
        return insns(method).stream().anyMatch(i -> i instanceof MethodInsnNode c && c.owner.equals(owner) && c.name.equals(name));
    }

    private static boolean calls(MethodNode method, String owner, String name, String desc) {
        return insns(method).stream().anyMatch(i -> i instanceof MethodInsnNode c && c.owner.equals(owner)
                && c.name.equals(name) && c.desc.equals(desc));
    }

    private static boolean reads(MethodNode method, String owner, String name) {
        return insns(method).stream().anyMatch(i -> i instanceof FieldInsnNode f && f.owner.equals(owner) && f.name.equals(name));
    }

    private static boolean news(MethodNode method, String type) {
        return insns(method).stream().anyMatch(i -> i instanceof TypeInsnNode n && n.getOpcode() == Opcodes.NEW
                && n.desc.equals(type));
    }

    // Whether any instruction in the class names the type, as an owner, a new or a descriptor part.
    private static boolean names(ClassNode node, String type) {
        for (MethodNode method : node.methods) {
            if (method.desc.contains("L" + type + ";")) return true;
            for (AbstractInsnNode insn : insns(method)) {
                if (insn instanceof MethodInsnNode c && (c.owner.equals(type) || c.desc.contains("L" + type + ";"))) return true;
                if (insn instanceof FieldInsnNode f && (f.owner.equals(type) || f.desc.contains("L" + type + ";"))) return true;
                if (insn instanceof TypeInsnNode n && n.desc.equals(type)) return true;
            }
        }
        return false;
    }

    private static List<AbstractInsnNode> insns(MethodNode method) {
        return List.of(method.instructions.toArray());
    }
}
