/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.fabric.Fabric_26_2_to_26_3;
import com.retromod.shim.fabric.Fabric_26_3_to_26_4;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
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

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Old client code that links on 26.3 and that 26.4 hid, moved or reshaped, from mods built for 26.3 and older. */
class OldClient264Test {

    private static final String WIDGET = "net/minecraft/client/gui/components/AbstractWidget";
    private static final String BUTTON = "net/minecraft/client/gui/components/Button";
    private static final String SCREENS = "net/minecraft/client/gui/screens/";
    private static final String RECIPE_BOOK = SCREENS + "recipebook/RecipeBookComponent";
    private static final String INVENTORY = SCREENS + "inventory/InventoryScreen";
    private static final String ADDRESS = "net/minecraft/client/multiplayer/resolver/ServerAddress";
    private static final String GUI = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
    private static final String ID = "Lnet/minecraft/resources/Identifier;";
    private static final String TAB_BUTTON = "net/minecraft/client/gui/components/TabButton";
    private static final String MENU_TAB_BUTTON = "net/minecraft/client/gui/components/tabs/MenuTabBar$MenuTabButton";
    private static final String OLD_TAB = "(Lnet/minecraft/client/gui/components/tabs/TabManager;"
            + "Lnet/minecraft/client/gui/components/tabs/Tab;II)V";
    private static final String CONTAINER = SCREENS + "inventory/AbstractContainerScreen";
    private static final String SLOT = "Lnet/minecraft/world/inventory/Slot;";
    private static final String SOUND_MANAGER = "Lnet/minecraft/client/sounds/SoundManager;";
    private static final String OLD_RESOLVE = "(" + SOUND_MANAGER + ")Lnet/minecraft/client/sounds/WeighedSoundEvents;";
    private static final String SUGGESTIONS = "net/minecraft/client/multiplayer/ClientSuggestionContext";

    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void reset() {
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = previousHost;
    }

    @Test
    void aScreenThatHidesAButtonCallsSetVisibleOn264() throws Exception {
        byte[] screen = oldScreen();
        Map<String, byte[]> host = Map.of(WIDGET.replace('/', '.'), widget264(), BUTTON.replace('/', '.'), button264());

        // 26.4 made the flag protected, so the screen built for 26.3 cannot write it.
        Throwable refused = assertThrows(InvocationTargetException.class, () -> hide(screen, host)).getCause();
        assertInstanceOf(IllegalAccessError.class, refused);

        assertEquals(Boolean.FALSE, hide(LegacyOldClient264Adapter.apply(screen), host),
                "the adapted screen hides the button through setVisible and reads it back through isVisible");
    }

    @Test
    void aWidgetsOwnFlagAndOtherVisibleFieldsStayFieldAccesses() {
        byte[] own = classWith("test/OwnWidget", BUTTON, mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, "test/OwnWidget", "visible", "Z");
            mv.visitInsn(Opcodes.POP);
            // A model part's flag is public on every host.
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitFieldInsn(Opcodes.GETFIELD, "net/minecraft/client/model/geom/ModelPart", "visible", "Z");
            mv.visitInsn(Opcodes.POP);
            // The tab overlay's flag is its own private one, opened by the mod's access widener.
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitFieldInsn(Opcodes.GETFIELD, "net/minecraft/client/gui/components/PlayerTabOverlay", "visible", "Z");
            mv.visitInsn(Opcodes.POP);
        });

        assertTrue(LegacyOldClient264Adapter.apply(own) == own, "nothing in this class needs a rewrite");
    }

    @Test
    void aSoundThatResolvesItselfGetsThe264ResolveMethod() {
        String sound = "test/OldSound";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, sound, null, "java/lang/Object",
                new String[] {"net/minecraft/client/resources/sounds/TickableSoundInstance"});
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "getOrResolve",
                "(Lnet/minecraft/client/sounds/SoundManager;)Lnet/minecraft/client/sounds/WeighedSoundEvents;", null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode adapted = read(LegacyOldClient264Adapter.apply(cw.toByteArray()));
        MethodNode bridge = method(adapted, "resolveAndSelectSound", "(Lnet/minecraft/client/sounds/SoundManager;)Z");

        assertNotNull(bridge, "26.4's sound engine calls resolveAndSelectSound on every sound");
        assertTrue(calls(bridge, sound, "getOrResolve"), "the bridge runs the mod's own resolution");
        assertTrue(calls(bridge, LegacyOldClient264Adapter.EMPTY_SOUNDS, "selected"), "and 26.3's checks on what it picked");
        assertVerifies(adapted);
    }

    @Test
    void movedAndHiddenMembersReachTheir264Forms() {
        RetromodTransformer t = host264();
        byte[] transformed = t.transformClass(oldJeiHelper(), "test/OldJeiHelper.class");
        ClassNode node = read(transformed);

        assertTrue(calls(method(node, "back", "()" + ID), LegacyOldScreens264.HELPER, "slotHighlightBack"),
                "the private highlight sprite reads the same id from the helper");
        assertTrue(calls(method(node, "x", "(L" + RECIPE_BOOK + ";)I"), RECIPE_BOOK, "getX"),
                "26.4 places the book widget at the old origin");
        assertTrue(calls(method(node, "tabs", "(L" + RECIPE_BOOK + ";)Ljava/util/List;"), LegacyOldScreens264.RECIPE_TABS,
                "tabButtons"), "the old tab list reads the tab bar's buttons");
        assertTrue(calls(method(node, "address", "()L" + ADDRESS + ";"), LegacyOldScreens264.HELPER, "serverAddress"),
                "an old address gets the empty query properties");
        assertTrue(calls(method(node, "mouseX", "(L" + INVENTORY + ";)F"), LegacyOldScreens264.HELPER, "xMouse"));
        assertTrue(calls(method(node, "keepMouse", "(L" + INVENTORY + ";)V"), LegacyOldScreens264.HELPER, "ignoreMouse"),
                "a new screen's mouse write has nothing to set, since the portrait reads the live mouse");
        assertTrue(reads(method(node, "empty", "()Lnet/minecraft/client/resources/sounds/Sound;"),
                LegacyOldClient264Adapter.EMPTY_SOUNDS, "EMPTY_SOUND"));
        assertTrue(calls(method(node, "tabButton", "()L" + MENU_TAB_BUTTON + ";"), LegacyOldScreens264.HELPER, "menuTabButton"),
                "26.4's menu tab button takes the title the old one read from its tab");
        assertTrue(calls(method(node, "sounds", "()Lnet/minecraft/client/sounds/WeighedSoundEvents;"), LegacyOldScreens264.HELPER,
                "weighedSoundEvents"), "the old subtitle key becomes the component 26.4 takes");
        assertTrue(calls(method(node, "deferred", "(" + GUI + ")V"), "net/minecraft/client/gui/GuiGraphicsExtractor",
                "extractDeferredElements", "()V"), "26.4's deferred elements read the mouse and tick from the extractor");
        MethodNode suggestions = method(node, "suggestions", "(L" + SUGGESTIONS + ";)V");
        assertTrue(calls(suggestions, LegacyCommandSourceBridge.HAS_PERMISSION_BRIDGE, "hasPermission"),
                "an old level check asks the context's permission set");
        assertTrue(calls(suggestions, SUGGESTIONS, "customTabSuggestions"));
        assertTrue(calls(method(node, "hide", "(L" + BUTTON + ";)V"), BUTTON, "setVisible"),
                "the transform path runs the visibility rewrite");
        assertVerifies(read(LegacyOldScreens264.generateHelper()));
    }

    @Test
    void anOldCycleButtonSubclassPassesItsNameAndDropsItsMessage() {
        String components = "net/minecraft/client/gui/components/";
        String cycle = components + "CycleButton";
        String abstractCycle = components + "AbstractCycleButton";
        String comp = "Lnet/minecraft/network/chat/Component;";
        String afterName = "ILjava/lang/Object;Ljava/util/function/Supplier;L" + abstractCycle + "$ValueListSupplier;"
                + "Ljava/util/function/Function;Ljava/util/function/Function;L" + abstractCycle + "$OnValueChange;"
                + "Lnet/minecraft/client/OptionInstance$TooltipSupplier;L" + cycle + "$DisplayState;L" + cycle + "$SpriteSupplier;";
        String oldDesc = "(IIII" + comp + comp + afterName + ")V";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/Toggle", null, cycle, null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        for (int i = 0; i < 4; i++) mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitLdcInsn("name");
        mv.visitInsn(Opcodes.ICONST_1);
        // The value, its default, the value list, two functions, the callback, the tooltip, the state and the sprite.
        for (int i = 0; i < 9; i++) mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, cycle, "<init>", oldDesc, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode node = read(host264().transformClass(cw.toByteArray(), "test/Toggle.class"));
        MethodNode constructor = method(node, "<init>", "()V");

        assertTrue(calls(constructor, cycle, "<init>", "(IIII" + comp + afterName + ")V"), "26.4's constructor takes the name alone");
        assertVerifies(node);
    }

    @Test
    void oldContainerScreenSlotCallsReachTheSlotWidgets() {
        String container = SCREENS + "inventory/AbstractContainerScreen";
        String slot = "Lnet/minecraft/world/inventory/Slot;";
        String input = "Lnet/minecraft/world/inventory/ContainerInput;";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/StorageScreen", null, container, null);
        MethodVisitor draw = cw.visitMethod(Opcodes.ACC_PUBLIC, "draw", "(" + GUI + slot + ")V", null, null);
        draw.visitCode();
        draw.visitVarInsn(Opcodes.ALOAD, 0);
        draw.visitVarInsn(Opcodes.ALOAD, 1);
        draw.visitInsn(Opcodes.ICONST_1);
        draw.visitInsn(Opcodes.ICONST_2);
        draw.visitMethodInsn(Opcodes.INVOKEVIRTUAL, container, "extractTooltip", "(" + GUI + "II)V", false);
        draw.visitVarInsn(Opcodes.ALOAD, 0);
        draw.visitVarInsn(Opcodes.ALOAD, 1);
        draw.visitVarInsn(Opcodes.ALOAD, 2);
        draw.visitInsn(Opcodes.ICONST_1);
        draw.visitInsn(Opcodes.ICONST_2);
        draw.visitMethodInsn(Opcodes.INVOKEVIRTUAL, container, "extractSlot", "(" + GUI + slot + "II)V", false);
        draw.visitVarInsn(Opcodes.ALOAD, 0);
        draw.visitVarInsn(Opcodes.ALOAD, 2);
        draw.visitInsn(Opcodes.DCONST_1);
        draw.visitInsn(Opcodes.DCONST_0);
        draw.visitMethodInsn(Opcodes.INVOKEVIRTUAL, container, "isHovering", "(" + slot + "DD)Z", false);
        draw.visitInsn(Opcodes.POP);
        draw.visitVarInsn(Opcodes.ALOAD, 0);
        draw.visitVarInsn(Opcodes.ALOAD, 2);
        draw.visitInsn(Opcodes.ICONST_0);
        draw.visitInsn(Opcodes.ICONST_0);
        draw.visitInsn(Opcodes.ACONST_NULL);
        draw.visitMethodInsn(Opcodes.INVOKEVIRTUAL, container, "slotClicked", "(" + slot + "II" + input + ")V", false);
        draw.visitInsn(Opcodes.RETURN);
        draw.visitMaxs(0, 0);
        draw.visitEnd();
        // An override of the old outside test that defers to the screen's own.
        MethodVisitor outside = cw.visitMethod(Opcodes.ACC_PROTECTED, "hasClickedOutside", "(DDII)Z", null, null);
        outside.visitCode();
        outside.visitVarInsn(Opcodes.ALOAD, 0);
        outside.visitVarInsn(Opcodes.DLOAD, 1);
        outside.visitVarInsn(Opcodes.DLOAD, 3);
        outside.visitVarInsn(Opcodes.ILOAD, 5);
        outside.visitVarInsn(Opcodes.ILOAD, 6);
        outside.visitMethodInsn(Opcodes.INVOKESPECIAL, container, "hasClickedOutside", "(DDII)Z", false);
        outside.visitInsn(Opcodes.IRETURN);
        outside.visitMaxs(0, 0);
        outside.visitEnd();
        cw.visitEnd();

        ClassNode node = read(host264().transformClass(cw.toByteArray(), "test/StorageScreen.class"));
        MethodNode run = method(node, "draw", "(" + GUI + slot + ")V");

        assertTrue(calls(run, LegacyOldScreens264.HELPER, "extractTooltip"), "slot widgets draw their own tooltips");
        assertTrue(calls(run, LegacyOldScreens264.HELPER, "extractSlot"));
        assertTrue(calls(run, LegacyOldScreens264.CONTAINER_SLOTS, "isHovering"));
        assertTrue(calls(run, LegacyOldScreens264.CONTAINER_SLOTS, "slotClicked"));
        assertTrue(calls(method(node, "hasClickedOutside", "(DDII)Z"), container, "hasClickedOutside", "(DD)Z"),
                "the override's super call reaches 26.4's test");
        assertTrue(calls(method(node, "hasClickedOutside", "(DD)Z"), "test/StorageScreen", "hasClickedOutside", "(DDII)Z"),
                "26.4 calls the new form, which runs the mod's override with the screen's position");
        assertVerifies(node);
    }

    @Test
    void aContainerMixinsOldOutsideShadowBecomesTheScreensOwnTest(@TempDir Path temp) throws Exception {
        // 26.4's container screen has only hasClickedOutside(DD)Z.
        byte[] adapted = adaptOnHost(temp, outsideShadowMixin(), "(DD)Z");

        ClassNode node = read(adapted);
        MethodNode shadow = method(node, "hasClickedOutside", "(DD)Z");
        assertNotNull(shadow.invisibleAnnotations, "the shadow keeps its @Shadow and now names the screen's own test");
        MethodNode click = method(node, "click", "(DD)Z");
        assertTrue(calls(click, "test/mixin/ContainerClickMixin", "hasClickedOutside", "(DD)Z"));
        List<Integer> ops = insns(click).stream().map(AbstractInsnNode::getOpcode).filter(op -> op >= 0).toList();
        assertEquals(List.of(Opcodes.ALOAD, Opcodes.DLOAD, Opcodes.DLOAD, Opcodes.ICONST_0, Opcodes.ICONST_0, Opcodes.POP,
                Opcodes.POP, Opcodes.INVOKEVIRTUAL, Opcodes.IRETURN), ops, "the call drops the corner it passed");
        assertVerifies(node);
    }

    @Test
    void aContainerMixinKeepsItsOutsideShadowWhileTheScreenHasTheOldTest(@TempDir Path temp) throws Exception {
        // 26.3's container screen still has hasClickedOutside(DDII)Z.
        byte[] mixin = outsideShadowMixin();

        assertArrayEquals(mixin, adaptOnHost(temp, mixin, "(DDII)Z"));
    }

    /** The adapter's output for {@code mixin} while the host's container screen declares only {@code outsideDesc}. */
    private static byte[] adaptOnHost(Path temp, byte[] mixin, String outsideDesc) throws Exception {
        ClassWriter screen = new ClassWriter(0);
        screen.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, CONTAINER, null, "java/lang/Object", null);
        screen.visitMethod(Opcodes.ACC_PROTECTED | Opcodes.ACC_ABSTRACT, "hasClickedOutside", outsideDesc, null, null).visitEnd();
        screen.visitEnd();
        Path jar = temp.resolve("screen.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry(CONTAINER + ".class"));
            out.write(screen.toByteArray());
            out.closeEntry();
        }
        ClassLoader previous = ClassResourceInspector.offlineHost();
        try (URLClassLoader host = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null)) {
            ClassResourceInspector.setOfflineHost(host);
            return LegacyOldClient264Adapter.apply(mixin);
        } finally {
            ClassResourceInspector.setOfflineHost(previous);
        }
    }

    /** A container screen mixin: a shadow of the old outside test and a call to it with the screen's corner. */
    private static byte[] outsideShadowMixin() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "test/mixin/ContainerClickMixin", null,
                "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, org.objectweb.asm.Type.getObjectType(CONTAINER));
        targets.visitEnd();
        mixin.visitEnd();
        MethodVisitor shadow = cw.visitMethod(Opcodes.ACC_PROTECTED | Opcodes.ACC_ABSTRACT, "hasClickedOutside", "(DDII)Z",
                null, null);
        shadow.visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", false).visitEnd();
        shadow.visitEnd();
        MethodVisitor click = cw.visitMethod(Opcodes.ACC_PRIVATE, "click", "(DD)Z", null, null);
        click.visitCode();
        click.visitVarInsn(Opcodes.ALOAD, 0);
        click.visitVarInsn(Opcodes.DLOAD, 1);
        click.visitVarInsn(Opcodes.DLOAD, 3);
        click.visitInsn(Opcodes.ICONST_0);
        click.visitInsn(Opcodes.ICONST_0);
        click.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "test/mixin/ContainerClickMixin", "hasClickedOutside", "(DDII)Z", false);
        click.visitInsn(Opcodes.IRETURN);
        click.visitMaxs(0, 0);
        click.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    @Test
    void aTabButtonSubclassPassesItsTabsTitleToSuper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/ModTabButton", null, TAB_BUTTON, null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", OLD_TAB, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ALOAD, 2);
        mv.visitVarInsn(Opcodes.ILOAD, 3);
        mv.visitVarInsn(Opcodes.ILOAD, 4);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, TAB_BUTTON, "<init>", OLD_TAB, false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode node = read(host264().transformClass(cw.toByteArray(), "test/ModTabButton.class"));
        MethodNode constructor = method(node, "<init>", OLD_TAB);

        assertTrue(calls(constructor, TAB_BUTTON, "<init>", OLD_TAB.replace("II)V", "IILnet/minecraft/network/chat/Component;)V")),
                "TabButton is abstract, so its subclasses' super call is the path that needs the title");
        assertVerifies(node);
    }

    @Test
    void aSubclassReadsTheBridgedConstantsThroughItsOwnName() {
        RetromodTransformer t = host264();
        Map<String, byte[]> jar = new HashMap<>();
        // Easy Magic's enchanting screen reads the sprite as its own; UniLib's pane reads the separator through its screen.
        jar.put("test/ModEnchantmentScreen", classWith("test/ModEnchantmentScreen", SCREENS + "inventory/EnchantmentScreen",
                mv -> readConstant(mv, "test/ModEnchantmentScreen", "ENCHANTMENT_SLOT_DISABLED_SPRITE")));
        jar.put("test/ExtendedScreen", classWith("test/ExtendedScreen", SCREENS + "Screen", mv -> {}));
        jar.put("test/ScrollPane", classWith("test/ScrollPane", "java/lang/Object",
                mv -> readConstant(mv, "test/ExtendedScreen", "INWORLD_HEADER_SEPARATOR")));
        // A screen that declares a constant of the same name reads its own.
        ClassWriter own = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        own.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/OwnSeparator", null, SCREENS + "Screen", null);
        own.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "INWORLD_FOOTER_SEPARATOR", ID, null, null)
                .visitEnd();
        MethodVisitor run = own.visitMethod(Opcodes.ACC_PUBLIC, "run", "()V", null, null);
        run.visitCode();
        readConstant(run, "test/OwnSeparator", "INWORLD_FOOTER_SEPARATOR");
        run.visitInsn(Opcodes.RETURN);
        run.visitMaxs(0, 0);
        run.visitEnd();
        own.visitEnd();
        jar.put("test/OwnSeparator", own.toByteArray());

        try (RetromodTransformer.JarClassBytesScope scope = t.pushJarClassBytesProvider(jar::get)) {
            MethodNode enchanting = method(read(t.transformClass(jar.get("test/ModEnchantmentScreen"),
                    "test/ModEnchantmentScreen.class")), "run", "()V");
            MethodNode pane = method(read(t.transformClass(jar.get("test/ScrollPane"), "test/ScrollPane.class")), "run", "()V");
            MethodNode separator = method(read(t.transformClass(jar.get("test/OwnSeparator"), "test/OwnSeparator.class")),
                    "run", "()V");

            assertTrue(calls(enchanting, LegacyOldScreens264.HELPER, "enchantmentSlotDisabled"),
                    "26.4's enchanting screen dropped the sprite, so a subclass's read gets the same id");
            assertTrue(calls(pane, LegacyOldScreens264.HELPER, "inworldHeaderSeparator"),
                    "26.4 made the separator private, so a read through a subclass gets the same id");
            assertTrue(reads(separator, "test/OwnSeparator", "INWORLD_FOOTER_SEPARATOR"));
        }
    }

    @Test
    void aContainerScreenThatHandlesItsOwnSlotsReachesThe264Internals() {
        RetromodTransformer t = host264();
        String screen = "test/StorageScreenBase";
        String event = "Lnet/minecraft/client/input/MouseButtonEvent;";
        // Sophisticated Core names each of these through its own screen class.
        byte[] old = classWith(screen, CONTAINER, mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitFieldInsn(Opcodes.PUTFIELD, screen, "hoveredSlot", SLOT);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, screen, "lastClickSlot", SLOT);
            mv.visitFieldInsn(Opcodes.PUTFIELD, screen, "lastClickSlot", SLOT);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, screen, "onStopHovering", "(" + SLOT + ")V", false);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, screen, "isQuickCrafting", "Z");
            mv.visitFieldInsn(Opcodes.PUTFIELD, screen, "isQuickCrafting", "Z");
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, screen, "checkHotbarMouseClicked", "(" + event + ")V", false);
        });

        MethodNode run;
        try (RetromodTransformer.JarClassBytesScope scope = t.pushJarClassBytesProvider(Map.of(screen, old)::get)) {
            run = method(read(t.transformClass(old, screen + ".class")), "run", "()V");
        }

        String hovered = "com/retromod/legacyapi/minecraft/client/gui/screens/inventory/LegacyHoveredSlot";
        String slots = LegacyOldScreens264.CONTAINER_SLOTS;
        assertTrue(calls(run, hovered, "setHoveredSlot"), "a screen's own hovered slot is kept for its own reads");
        assertTrue(calls(run, slots, "lastClickSlot") && calls(run, slots, "setLastClickSlot"));
        assertTrue(calls(run, slots, "onStopHovering"), "26.4 tells the slot's widget instead");
        assertTrue(calls(run, slots, "isQuickCrafting") && calls(run, slots, "setQuickCrafting"),
                "26.4 made the flag private");
        assertTrue(calls(run, slots, "checkHotbarMouseClicked"));
        assertFalse(reads(run, screen, "hoveredSlot") || reads(run, screen, "lastClickSlot")
                || reads(run, screen, "isQuickCrafting"), "no field 26.4 removed or hid is left");
    }

    @Test
    void anOldSoundResolvesThe264WayFromCallsAndSuperCalls() {
        RetromodTransformer t = host264();
        String sounds = "net/minecraft/client/resources/sounds/";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/OldSound", null, sounds + "AbstractSoundInstance", null);
        // An override that adds to the sound's own resolution, and a caller like SecurityCraft's alarm.
        MethodVisitor override = cw.visitMethod(Opcodes.ACC_PUBLIC, "getOrResolve", OLD_RESOLVE, null, null);
        override.visitCode();
        override.visitVarInsn(Opcodes.ALOAD, 0);
        override.visitVarInsn(Opcodes.ALOAD, 1);
        override.visitMethodInsn(Opcodes.INVOKESPECIAL, sounds + "AbstractSoundInstance", "getOrResolve", OLD_RESOLVE, false);
        override.visitInsn(Opcodes.ARETURN);
        override.visitMaxs(0, 0);
        override.visitEnd();
        MethodVisitor caller = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "alarm",
                "(L" + sounds + "SimpleSoundInstance;L" + sounds + "SoundInstance;" + SOUND_MANAGER + ")V", null, null);
        caller.visitCode();
        caller.visitVarInsn(Opcodes.ALOAD, 0);
        caller.visitVarInsn(Opcodes.ALOAD, 2);
        caller.visitMethodInsn(Opcodes.INVOKEVIRTUAL, sounds + "SimpleSoundInstance", "getOrResolve", OLD_RESOLVE, false);
        caller.visitInsn(Opcodes.POP);
        caller.visitVarInsn(Opcodes.ALOAD, 1);
        caller.visitVarInsn(Opcodes.ALOAD, 2);
        caller.visitMethodInsn(Opcodes.INVOKEINTERFACE, sounds + "SoundInstance", "getOrResolve", OLD_RESOLVE, true);
        caller.visitInsn(Opcodes.POP);
        caller.visitInsn(Opcodes.RETURN);
        caller.visitMaxs(0, 0);
        caller.visitEnd();
        cw.visitEnd();

        ClassNode node = read(t.transformClass(cw.toByteArray(), "test/OldSound.class"));
        MethodNode own = method(node, "getOrResolve", OLD_RESOLVE);
        MethodNode alarm = method(node, "alarm", "(L" + sounds + "SimpleSoundInstance;L" + sounds + "SoundInstance;"
                + SOUND_MANAGER + ")V");

        assertTrue(calls(own, sounds + "AbstractSoundInstance", "resolveAndSelectSound"),
                "the super call runs the superclass's 26.4 resolution, not the override again through the new bridge");
        assertFalse(calls(own, LegacyOldClient264Adapter.EMPTY_SOUNDS, "superGetOrResolve"));
        assertNotNull(method(node, "resolveAndSelectSound", "(" + SOUND_MANAGER + ")Z"), "26.4 calls the new form");
        assertEquals(2, insns(alarm).stream().filter(i -> i instanceof MethodInsnNode c
                && c.owner.equals(LegacyOldClient264Adapter.EMPTY_SOUNDS) && c.name.equals("getOrResolve")).count(),
                "26.4 removed getOrResolve from every sound class");
        assertVerifies(node);
    }

    @Test
    void anOldSlotsOverrideDrawsInContainerSpaceAndItsSuperCallInScreenSpace() {
        String g = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;";
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/SlotsScreen", null, CONTAINER, null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PROTECTED, "extractSlots", "(" + g + "II)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, 1);
        mv.visitVarInsn(Opcodes.ILOAD, 2);
        mv.visitVarInsn(Opcodes.ILOAD, 3);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, CONTAINER, "extractSlots", "(" + g + "II)V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        ClassNode node = read(LegacyGuiExtract264Adapter.apply(cw.toByteArray()));
        MethodNode bridge = method(node, "extractSlots", "(" + g + ")V");
        MethodNode old = method(node, "extractSlots", "(" + g + "II)V");

        assertTrue(calls(bridge, "org/joml/Matrix3x2fStack", "translate") && calls(bridge, "org/joml/Matrix3x2fStack", "popMatrix"),
                "26.3 called the override after moving to the container's corner");
        assertTrue(reads(bridge, "test/SlotsScreen", "leftPos") && reads(bridge, "test/SlotsScreen", "topPos"));
        assertTrue(calls(old, CONTAINER, "extractSlots", "(" + g + ")V"), "the super call takes 26.4's form");
        assertTrue(calls(old, "org/joml/Matrix3x2fStack", "translate") && calls(old, "org/joml/Matrix3x2fStack", "popMatrix"),
                "and steps back to screen space, where 26.4 draws its slot widgets");
        assertVerifies(node);
    }

    // GETSTATIC owner.name, as javac writes a constant read by its simple name.
    private static void readConstant(MethodVisitor mv, String owner, String name) {
        mv.visitFieldInsn(Opcodes.GETSTATIC, owner, name, ID);
        mv.visitInsn(Opcodes.POP);
    }

    @Test
    void the263HostKeepsEveryOldForm() {
        RetromodVersion.TARGET_MC_VERSION = "26.3";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        new Fabric_26_2_to_26_3().registerRedirects(t);

        ClassNode node = read(t.transformClass(oldJeiHelper(), "test/OldJeiHelper.class"));

        assertTrue(calls(method(node, "x", "(L" + RECIPE_BOOK + ";)I"), RECIPE_BOOK, "getXOrigin"));
        assertTrue(reads(method(node, "hide", "(L" + BUTTON + ";)V"), BUTTON, "visible"));
        assertTrue(news(method(node, "address", "()L" + ADDRESS + ";"), ADDRESS));
    }

    @Test
    void anEffectsListDrawCallDropsTheMouseButAnAdvancementCallKeepsIt() {
        String effects = SCREENS + "inventory/EffectsInInventory";
        String advancement = SCREENS + "advancements/AdvancementWidget";
        byte[] old = classWith("test/OldEffects", "java/lang/Object", mv -> {
            for (String owner : new String[] {effects, advancement}) {
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ACONST_NULL);
                mv.visitInsn(Opcodes.ICONST_1);
                mv.visitInsn(Opcodes.ICONST_2);
                mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, "extractRenderState", "(" + GUI + "II)V", false);
            }
        });

        MethodNode run = method(read(LegacyGuiExtract264Adapter.apply(old)), "run", "()V");

        assertTrue(calls(run, effects, "extractRenderState", "(" + GUI + ")V"), "26.4's effects list takes the extractor alone");
        assertTrue(calls(run, advancement, "extractRenderState", "(" + GUI + "II)V"), "26.4 kept this one's mouse");
    }

    private static RetromodTransformer host264() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        new Fabric_26_3_to_26_4().registerRedirects(t);
        return t;
    }

    // A 26.3 mod's helper class with one method per old member.
    private static byte[] oldJeiHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/OldJeiHelper", null, "java/lang/Object", null);
        staticMethod(cw, "back", "()" + ID, mv -> {
            mv.visitFieldInsn(Opcodes.GETSTATIC, SCREENS + "inventory/AbstractContainerScreen", "SLOT_HIGHLIGHT_BACK_SPRITE", ID);
            mv.visitInsn(Opcodes.ARETURN);
        });
        staticMethod(cw, "x", "(L" + RECIPE_BOOK + ";)I", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, RECIPE_BOOK, "getXOrigin", "()I", false);
            mv.visitInsn(Opcodes.IRETURN);
        });
        staticMethod(cw, "tabs", "(L" + RECIPE_BOOK + ";)Ljava/util/List;", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, RECIPE_BOOK, "tabButtons", "Ljava/util/List;");
            mv.visitInsn(Opcodes.ARETURN);
        });
        staticMethod(cw, "address", "()L" + ADDRESS + ";", mv -> {
            mv.visitTypeInsn(Opcodes.NEW, ADDRESS);
            mv.visitInsn(Opcodes.DUP);
            mv.visitLdcInsn("localhost");
            mv.visitIntInsn(Opcodes.SIPUSH, 25565);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, ADDRESS, "<init>", "(Ljava/lang/String;I)V", false);
            mv.visitInsn(Opcodes.ARETURN);
        });
        staticMethod(cw, "mouseX", "(L" + INVENTORY + ";)F", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, INVENTORY, "xMouse", "F");
            mv.visitInsn(Opcodes.FRETURN);
        });
        staticMethod(cw, "tabButton", "()L" + MENU_TAB_BUTTON + ";", mv -> {
            mv.visitTypeInsn(Opcodes.NEW, MENU_TAB_BUTTON);
            mv.visitInsn(Opcodes.DUP);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.ICONST_2);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, MENU_TAB_BUTTON, "<init>", OLD_TAB, false);
            mv.visitInsn(Opcodes.ARETURN);
        });
        staticMethod(cw, "sounds", "()Lnet/minecraft/client/sounds/WeighedSoundEvents;", mv -> {
            mv.visitTypeInsn(Opcodes.NEW, "net/minecraft/client/sounds/WeighedSoundEvents");
            mv.visitInsn(Opcodes.DUP);
            mv.visitInsn(Opcodes.ACONST_NULL);
            mv.visitLdcInsn("subtitles.block.generic.break");
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "net/minecraft/client/sounds/WeighedSoundEvents", "<init>",
                    "(" + ID + "Ljava/lang/String;)V", false);
            mv.visitInsn(Opcodes.ARETURN);
        });
        staticMethod(cw, "deferred", "(" + GUI + ")V", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitInsn(Opcodes.ICONST_2);
            mv.visitInsn(Opcodes.FCONST_0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "net/minecraft/client/gui/GuiGraphicsExtractor", "extractDeferredElements",
                    "(IIF)V", false);
            mv.visitInsn(Opcodes.RETURN);
        });
        staticMethod(cw, "suggestions", "(L" + SUGGESTIONS + ";)V", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitInsn(Opcodes.ICONST_2);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SUGGESTIONS, "hasPermission", "(I)Z", false);
            mv.visitInsn(Opcodes.POP);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, SUGGESTIONS, "getCustomTabSugggestions", "()Ljava/util/Collection;", false);
            mv.visitInsn(Opcodes.POP);
            mv.visitInsn(Opcodes.RETURN);
        });
        staticMethod(cw, "keepMouse", "(L" + INVENTORY + ";)V", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitInsn(Opcodes.FCONST_1);
            mv.visitFieldInsn(Opcodes.PUTFIELD, INVENTORY, "xMouse", "F");
            mv.visitInsn(Opcodes.RETURN);
        });
        staticMethod(cw, "empty", "()Lnet/minecraft/client/resources/sounds/Sound;", mv -> {
            mv.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/client/sounds/SoundManager", "EMPTY_SOUND",
                    "Lnet/minecraft/client/resources/sounds/Sound;");
            mv.visitInsn(Opcodes.ARETURN);
        });
        staticMethod(cw, "hide", "(L" + BUTTON + ";)V", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitFieldInsn(Opcodes.PUTFIELD, BUTTON, "visible", "Z");
            mv.visitInsn(Opcodes.RETURN);
        });
        cw.visitEnd();
        return cw.toByteArray();
    }

    // A 26.3 screen helper: hide(button) writes the flag and reads it back.
    private static byte[] oldScreen() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "test/OldScreen", null, "java/lang/Object", null);
        staticMethod(cw, "hide", "(L" + BUTTON + ";)Z", mv -> {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitFieldInsn(Opcodes.PUTFIELD, BUTTON, "visible", "Z");
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, BUTTON, "visible", "Z");
            mv.visitInsn(Opcodes.IRETURN);
        });
        cw.visitEnd();
        return cw.toByteArray();
    }

    // 26.4's AbstractWidget as far as visibility goes: a protected flag behind a public getter and setter.
    private static byte[] widget264() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, WIDGET, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PROTECTED, "visible", "Z", null, null).visitEnd();
        constructor(cw, "java/lang/Object", true);
        MethodVisitor get = cw.visitMethod(Opcodes.ACC_PUBLIC, "isVisible", "()Z", null, null);
        get.visitCode();
        get.visitVarInsn(Opcodes.ALOAD, 0);
        get.visitFieldInsn(Opcodes.GETFIELD, WIDGET, "visible", "Z");
        get.visitInsn(Opcodes.IRETURN);
        get.visitMaxs(0, 0);
        get.visitEnd();
        MethodVisitor set = cw.visitMethod(Opcodes.ACC_PUBLIC, "setVisible", "(Z)V", null, null);
        set.visitCode();
        set.visitVarInsn(Opcodes.ALOAD, 0);
        set.visitVarInsn(Opcodes.ILOAD, 1);
        set.visitFieldInsn(Opcodes.PUTFIELD, WIDGET, "visible", "Z");
        set.visitInsn(Opcodes.RETURN);
        set.visitMaxs(0, 0);
        set.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] button264() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, BUTTON, null, WIDGET, null);
        constructor(cw, WIDGET, false);
        cw.visitEnd();
        return cw.toByteArray();
    }

    // A widget starts shown, as on the host.
    private static void constructor(ClassWriter cw, String superName, boolean shown) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
        if (shown) {
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitFieldInsn(Opcodes.PUTFIELD, WIDGET, "visible", "Z");
        }
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static Object hide(byte[] screen, Map<String, byte[]> host) throws Exception {
        Map<String, byte[]> classes = new HashMap<>(host);
        classes.put("test.OldScreen", screen);
        ClassLoader loader = new ClassLoader(null) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = classes.get(name);
                if (bytes == null) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
        Class<?> button = loader.loadClass(BUTTON.replace('/', '.'));
        Method hide = loader.loadClass("test.OldScreen").getMethod("hide", button);
        return hide.invoke(null, button.getConstructor().newInstance());
    }

    private static byte[] classWith(String name, String superName, Consumer<MethodVisitor> body) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, name, null, superName, null);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "run", "()V", null, null);
        mv.visitCode();
        body.accept(mv);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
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

    private static List<AbstractInsnNode> insns(MethodNode method) {
        return List.of(method.instructions.toArray());
    }
}
