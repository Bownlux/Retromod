/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.fabric.Fabric_26_3_to_26_4;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static java.util.Map.entry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Old container screen calls and narration overrides, run against 26.4-shaped stand-ins after Retromod adapts them. */
class OldClient264RuntimeTest {

    private static final String INVENTORY = "com/retromod/legacyapi/minecraft/client/gui/screens/inventory/";
    private static final String SLOTS = INVENTORY + "LegacyContainerSlots";
    private static final String HOVERED = INVENTORY + "LegacyHoveredSlot";
    private static final String WIDGET = "net/minecraft/client/gui/components/AbstractWidget";
    private static final String NARRATION = "net/minecraft/client/gui/narration/";
    private static final String PRIORITY = "L" + NARRATION + "NarratableEntry$NarrationPriority;";

    // 26.4's shapes: slot widgets sit in groups, a click names the widget, and narration takes its trigger.
    private static final Map<String, String> SOURCES = Map.ofEntries(
            entry("net/minecraft/world/inventory/Slot.java", """
                    package net.minecraft.world.inventory;
                    public class Slot {
                        public int x;
                        public int y;
                        public int index;
                        public Slot(int index) { this.index = index; }
                    }"""),
            entry("net/minecraft/world/inventory/ContainerInput.java", """
                    package net.minecraft.world.inventory;
                    public enum ContainerInput { PICKUP }"""),
            entry("net/minecraft/client/gui/components/inventory/SlotWidget.java", """
                    package net.minecraft.client.gui.components.inventory;
                    import net.minecraft.world.inventory.Slot;
                    public class SlotWidget {
                        private final Slot slot;
                        private final Object itemSlotMouseAction = new Object();
                        public boolean stoppedHovering;
                        public SlotWidget(Slot slot) { this.slot = slot; }
                        public Slot slot() { return slot; }
                        public void onStopHovering() { stoppedHovering = true; }
                    }"""),
            entry("net/minecraft/client/gui/components/inventory/SlotGroup.java", """
                    package net.minecraft.client.gui.components.inventory;
                    import java.util.List;
                    public final class SlotGroup {
                        private final List<SlotWidget> slots;
                        public SlotGroup(List<SlotWidget> slots) { this.slots = slots; }
                        public List<SlotWidget> children() { return slots; }
                    }"""),
            entry("net/minecraft/client/gui/screens/inventory/AbstractContainerScreen.java", """
                    package net.minecraft.client.gui.screens.inventory;
                    import java.util.List;
                    import net.minecraft.client.gui.components.inventory.SlotWidget;
                    import net.minecraft.world.inventory.ContainerInput;
                    public abstract class AbstractContainerScreen<T> {
                        private final List<Object> children;
                        public SlotWidget hovered;
                        public SlotWidget clickedWidget;
                        public int clickedId;
                        protected AbstractContainerScreen(List<Object> children) { this.children = children; }
                        public List<Object> children() { return children; }
                        protected SlotWidget getHoveredSlot() { return hovered; }
                        protected void slotClicked(SlotWidget widget, int id, int button, ContainerInput input) {
                            clickedWidget = widget;
                            clickedId = id;
                        }
                    }"""),
            entry("net/minecraft/client/KeyMapping.java", """
                    package net.minecraft.client;
                    public class KeyMapping {
                        public boolean matchesMouse(net.minecraft.client.input.MouseButtonEvent event) { return false; }
                    }"""),
            entry("net/minecraft/client/input/MouseButtonEvent.java", """
                    package net.minecraft.client.input;
                    public final class MouseButtonEvent {}"""),
            entry("mod/ChestScreen.java", """
                    package mod;
                    public final class ChestScreen extends net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<Object> {
                        public ChestScreen(java.util.List<Object> children) { super(children); }
                    }"""),
            entry("net/minecraft/client/gui/narration/NarrationTrigger.java", """
                    package net.minecraft.client.gui.narration;
                    public enum NarrationTrigger { MOUSE, KEYBOARD, SYSTEM }"""),
            entry("net/minecraft/client/gui/narration/NarratableEntry.java", """
                    package net.minecraft.client.gui.narration;
                    public interface NarratableEntry {
                        NarrationPriority narrationPriority(NarrationTrigger trigger);
                        enum NarrationPriority { NONE, HOVERED, FOCUSED }
                    }"""),
            entry("net/minecraft/client/gui/components/AbstractWidget.java", """
                    package net.minecraft.client.gui.components;
                    import net.minecraft.client.gui.narration.NarratableEntry;
                    import net.minecraft.client.gui.narration.NarrationTrigger;
                    public abstract class AbstractWidget implements NarratableEntry {
                        public NarrationPriority narrationPriority(NarrationTrigger trigger) { return NarrationPriority.HOVERED; }
                    }"""));

    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void reset() {
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        RetromodVersion.TARGET_MC_VERSION = previousHost;
    }

    @Test
    void anOldSlotClickReachesTheWidgetInsideItsSlotGroup(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir, Map.of())) {
            Screen screen = new Screen(loader);
            Object shown = screen.slot(3);
            Object widget = screen.widget(shown);
            Object hidden = screen.slot(7);
            screen.open(List.of(screen.group(List.of(screen.widget(screen.slot(0)), widget))));

            screen.click(shown, 99);
            assertSame(widget, screen.field("clickedWidget"), "26.4 adds slot widgets inside SlotGroup widgets");
            assertEquals(3, screen.field("clickedId"), "26.3 sent the slot's own index");

            screen.click(hidden, 99);
            assertNull(screen.field("clickedWidget"), "a slot the screen shows no widget for clicks no widget");
            assertEquals(7, screen.field("clickedId"), "and still sends the slot's own index");

            screen.click(null, -999);
            assertEquals(-999, screen.field("clickedId"), "a click outside every slot keeps the id the caller passed");

            screen.call(SLOTS, "onStopHovering", shown);
            assertEquals(Boolean.TRUE, widget.getClass().getField("stoppedHovering").get(widget),
                    "the slot's widget tells its item action the mouse left");
        }
    }

    @Test
    void oldSlotMouseActionsAreTheHoveredWidgetsAction(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir, Map.of())) {
            Screen screen = new Screen(loader);
            Object first = screen.widget(screen.slot(0));
            Object second = screen.widget(screen.slot(1));
            screen.open(List.of(screen.group(List.of(first, second))));

            assertEquals(List.of(), screen.call(SLOTS, "itemSlotMouseActions"), "nothing hovered, no action to ask");
            screen.setField("hovered", second);
            Field action = second.getClass().getDeclaredField("itemSlotMouseAction");
            action.setAccessible(true);
            assertEquals(List.of(action.get(second)), screen.call(SLOTS, "itemSlotMouseActions"),
                    "26.4 gives each slot widget its own action, and the hovered slot's is the one that acts on it");
        }
    }

    @Test
    void aWrittenHoveredSlotLastsWhileTheMouseStaysOnTheSameWidget(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir, Map.of())) {
            Screen screen = new Screen(loader);
            Object first = screen.widget(screen.slot(0));
            Object second = screen.widget(screen.slot(1));
            Object own = screen.slot(42);
            screen.open(List.of(screen.group(List.of(first, second))));
            screen.setField("hovered", first);

            screen.call(HOVERED, "setHoveredSlot", own);
            assertSame(own, screen.call(HOVERED, "hoveredSlot"), "a screen that works out its own hovered slot reads it back");

            screen.setField("hovered", second);
            assertSame(second.getClass().getMethod("slot").invoke(second), screen.call(HOVERED, "hoveredSlot"),
                    "once the mouse moves on, 26.4's hovered widget answers, as 26.3 worked the field out again");
        }
    }

    @Test
    void oldNarrationPrioritiesAnswer264WithoutLoopingThroughTheirSuperCall(@TempDir Path dir) throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer t = RetromodTransformer.getInstance();
        t.clearRedirectsForTesting();
        new Fabric_26_3_to_26_4().registerRedirects(t);
        byte[] entry = t.transformClass(oldEntry(), "mod/CategoryLabel.class");
        byte[] widget = t.transformClass(oldWidget(), "mod/OldWidget.class");

        try (URLClassLoader loader = load(dir, Map.of("mod/CategoryLabel", entry, "mod/OldWidget", widget))) {
            Class<?> trigger = loader.loadClass(NARRATION.replace('/', '.') + "NarrationTrigger");
            Object system = trigger.getField("SYSTEM").get(null);

            assertEquals("FOCUSED", priority(loader, "mod.CategoryLabel", trigger, system),
                    "an entry that implements only the old method answers 26.4's call with it");
            assertEquals("HOVERED", priority(loader, "mod.OldWidget", trigger, system),
                    "the old override's super call reaches the widget's 26.4 answer, not the override again");
        }
    }

    private static String priority(ClassLoader loader, String name, Class<?> trigger, Object value) throws Exception {
        Object instance = loader.loadClass(name).getConstructor().newInstance();
        return String.valueOf(instance.getClass().getMethod("narrationPriority", trigger).invoke(instance, value));
    }

    // A 26.3 list entry: implements NarratableEntry directly and answers the old, trigger-less call.
    private static byte[] oldEntry() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "mod/CategoryLabel", null, "java/lang/Object",
                new String[] {NARRATION + "NarratableEntry"});
        constructor(cw, "java/lang/Object");
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "narrationPriority", "()" + PRIORITY, null, null);
        mv.visitCode();
        mv.visitFieldInsn(Opcodes.GETSTATIC, NARRATION + "NarratableEntry$NarrationPriority", "FOCUSED", PRIORITY);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    // A 26.3 widget whose override defers to the widget's own answer.
    private static byte[] oldWidget() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "mod/OldWidget", null, WIDGET, null);
        constructor(cw, WIDGET);
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "narrationPriority", "()" + PRIORITY, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, WIDGET, "narrationPriority", "()" + PRIORITY, false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void constructor(ClassWriter cw, String superName) {
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    /** A mod's container screen built from the stand-ins, and the rebuilt helpers called on it. */
    private static final class Screen {
        private final ClassLoader loader;
        private Object screen;

        Screen(ClassLoader loader) {
            this.loader = loader;
        }

        Object slot(int index) throws Exception {
            return type("net.minecraft.world.inventory.Slot").getConstructor(int.class).newInstance(index);
        }

        Object widget(Object slot) throws Exception {
            return type("net.minecraft.client.gui.components.inventory.SlotWidget").getConstructor(slot.getClass())
                    .newInstance(slot);
        }

        Object group(List<Object> widgets) throws Exception {
            return type("net.minecraft.client.gui.components.inventory.SlotGroup").getConstructor(List.class)
                    .newInstance(widgets);
        }

        void open(List<Object> children) throws Exception {
            screen = type("mod.ChestScreen").getConstructor(List.class).newInstance(children);
        }

        Object field(String name) throws Exception {
            return screenField(name).get(screen);
        }

        void setField(String name, Object value) throws Exception {
            screenField(name).set(screen, value);
        }

        // screen.slotClicked(slot, id, 0, PICKUP) as the old call reaches it.
        void click(Object slot, int id) throws Exception {
            Object pickup = type("net.minecraft.world.inventory.ContainerInput").getEnumConstants()[0];
            call(SLOTS, "slotClicked", slot, id, 0, pickup);
        }

        // A rebuilt helper that takes the screen first, as the redirected call passes it.
        Object call(String helper, String name, Object... args) throws Exception {
            Object[] full = new Object[args.length + 1];
            full[0] = screen;
            System.arraycopy(args, 0, full, 1, args.length);
            for (Method method : type(helper.replace('/', '.')).getMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == full.length) return method.invoke(null, full);
            }
            throw new AssertionError(helper + "." + name + " with " + full.length + " arguments is missing");
        }

        private Field screenField(String name) throws Exception {
            return type("net.minecraft.client.gui.screens.inventory.AbstractContainerScreen").getField(name);
        }

        private Class<?> type(String name) throws ClassNotFoundException {
            return loader.loadClass(name);
        }
    }

    // Compiles the stand-ins and loads them with the rebuilt helpers and the adapted mod classes, as a mod jar holds them.
    private static URLClassLoader load(Path dir, Map<String, byte[]> modClasses) throws Exception {
        Path src = dir.resolve("src");
        Path out = dir.resolve("out");
        List<String> files = new ArrayList<>();
        for (Map.Entry<String, String> source : SOURCES.entrySet()) {
            Path file = src.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            files.add(file.toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "a JDK compiler");
        List<String> args = new ArrayList<>(List.of("-d", out.toString()));
        args.addAll(files);
        assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])), "stand-ins compile");
        for (String rebuilt : List.of(SLOTS, HOVERED, HOVERED + "$Written")) {
            try (InputStream in = OldClient264RuntimeTest.class.getClassLoader().getResourceAsStream(rebuilt + ".class")) {
                assertNotNull(in, rebuilt + " is on the test classpath");
                write(out, rebuilt, in.readAllBytes());
            }
        }
        for (Map.Entry<String, byte[]> mod : modClasses.entrySet()) {
            write(out, mod.getKey(), mod.getValue());
        }
        return new URLClassLoader(new URL[] {out.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    private static void write(Path out, String name, byte[] bytes) throws Exception {
        Path file = out.resolve(name + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
    }
}
