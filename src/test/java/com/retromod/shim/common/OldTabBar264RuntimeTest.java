/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.mixin.MixinCompatibilityTransformer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** A 26.1 subclass of the tab bar and its accessor of the bar's row and width, run on 26.4-shaped stand-ins of the game classes. */
class OldTabBar264RuntimeTest {

    private static final String BAR = "net/minecraft/client/gui/components/tabs/TabNavigationBar";
    private static final String MANAGER = "Lnet/minecraft/client/gui/components/tabs/TabManager;";
    private static final String OLD_BAR = "(I" + MANAGER + "Ljava/lang/Iterable;)V";
    private static final String ROW = "Lnet/minecraft/client/gui/layouts/LinearLayout;";
    private static final String SCROLLING_BAR = "mod/ScrollingBar";
    private static final String ACCESSOR = "mod/BarAccessor";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String ACCESSOR_ANNOTATION = "Lorg/spongepowered/asm/mixin/gen/Accessor;";

    // 26.4's shapes, written for this test: the bar keeps one row per tab group in a frame, and its width as a widget.
    private static final Map<String, String> HOST = Map.ofEntries(
            Map.entry("net/minecraft/network/chat/Component.java", """
                    package net.minecraft.network.chat;
                    public interface Component {
                        static MutableComponent empty() { return new MutableComponent(""); }
                        static MutableComponent literal(String text) { return new MutableComponent(text); }
                        String getString();
                    }"""),
            Map.entry("net/minecraft/network/chat/MutableComponent.java", """
                    package net.minecraft.network.chat;
                    public class MutableComponent implements Component {
                        private final String text;
                        MutableComponent(String text) { this.text = text; }
                        public String getString() { return text; }
                    }"""),
            Map.entry("net/minecraft/client/gui/layouts/LayoutElement.java", """
                    package net.minecraft.client.gui.layouts;
                    public interface LayoutElement {
                        void setX(int x);
                        void setY(int y);
                        int getX();
                        int getY();
                        int getWidth();
                        int getHeight();
                    }"""),
            Map.entry("net/minecraft/client/gui/layouts/Layout.java", """
                    package net.minecraft.client.gui.layouts;
                    import java.util.function.Consumer;
                    public interface Layout extends LayoutElement {
                        void visitChildren(Consumer<LayoutElement> visitor);
                        default void arrangeElements() {}
                    }"""),
            Map.entry("net/minecraft/client/gui/layouts/FrameLayout.java", """
                    package net.minecraft.client.gui.layouts;
                    import java.util.ArrayList;
                    import java.util.List;
                    import java.util.function.Consumer;
                    public class FrameLayout implements Layout {
                        private final List<LayoutElement> children = new ArrayList<>();
                        private int x;
                        private int y;
                        public void addChild(LayoutElement child) { children.add(child); }
                        public void visitChildren(Consumer<LayoutElement> visitor) { children.forEach(visitor); }
                        public void setX(int x) { this.x = x; }
                        public void setY(int y) { this.y = y; }
                        public int getX() { return x; }
                        public int getY() { return y; }
                        public int getWidth() { return 0; }
                        public int getHeight() { return 0; }
                    }"""),
            // A row places its children one after another from its own position, and moving it moves them.
            Map.entry("net/minecraft/client/gui/layouts/LinearLayout.java", """
                    package net.minecraft.client.gui.layouts;
                    import java.util.ArrayList;
                    import java.util.List;
                    import java.util.function.Consumer;
                    public class LinearLayout implements Layout {
                        public enum Orientation { HORIZONTAL, VERTICAL }
                        private final List<LayoutElement> children = new ArrayList<>();
                        private int x;
                        private int y;
                        public void addChild(LayoutElement child) { children.add(child); }
                        public void visitChildren(Consumer<LayoutElement> visitor) { children.forEach(visitor); }
                        public void arrangeElements() {
                            int at = x;
                            for (LayoutElement child : children) {
                                child.setX(at);
                                child.setY(y);
                                at += child.getWidth();
                            }
                        }
                        public void setX(int x) {
                            for (LayoutElement child : children) child.setX(child.getX() + x - this.x);
                            this.x = x;
                        }
                        public void setY(int y) {
                            for (LayoutElement child : children) child.setY(child.getY() + y - this.y);
                            this.y = y;
                        }
                        public int getX() { return x; }
                        public int getY() { return y; }
                        public int getWidth() { return 0; }
                        public int getHeight() { return 0; }
                    }"""),
            Map.entry("net/minecraft/client/gui/components/AbstractWidget.java", """
                    package net.minecraft.client.gui.components;
                    import net.minecraft.client.gui.layouts.LayoutElement;
                    public abstract class AbstractWidget implements LayoutElement {
                        protected int width;
                        protected int height;
                        private int x;
                        private int y;
                        protected AbstractWidget(int x, int y, int width, int height) {
                            this.x = x;
                            this.y = y;
                            this.width = width;
                            this.height = height;
                        }
                        public void setX(int x) { this.x = x; }
                        public void setY(int y) { this.y = y; }
                        public int getX() { return x; }
                        public int getY() { return y; }
                        public int getWidth() { return width; }
                        public int getHeight() { return height; }
                        public void setWidth(int width) { this.width = width; }
                    }"""),
            Map.entry("net/minecraft/client/gui/components/TabButton.java", """
                    package net.minecraft.client.gui.components;
                    import net.minecraft.client.gui.components.tabs.Tab;
                    import net.minecraft.client.gui.components.tabs.TabManager;
                    public abstract class TabButton extends AbstractWidget {
                        private final Tab tab;
                        protected TabButton(TabManager manager, Tab tab, int width, int height) {
                            super(0, 0, width, height);
                            this.tab = tab;
                        }
                        public Tab tab() { return tab; }
                    }"""),
            Map.entry("net/minecraft/client/gui/components/tabs/Tab.java", """
                    package net.minecraft.client.gui.components.tabs;
                    public interface Tab {}"""),
            Map.entry("net/minecraft/client/gui/components/tabs/GridLayoutTab.java", """
                    package net.minecraft.client.gui.components.tabs;
                    public class GridLayoutTab implements Tab {}"""),
            Map.entry("net/minecraft/client/gui/components/tabs/TabManager.java", """
                    package net.minecraft.client.gui.components.tabs;
                    public class TabManager {}"""),
            Map.entry("net/minecraft/client/gui/components/tabs/TabNavigationBar.java", """
                    package net.minecraft.client.gui.components.tabs;
                    import java.util.ArrayList;
                    import java.util.List;
                    import java.util.Map;
                    import net.minecraft.client.gui.components.AbstractWidget;
                    import net.minecraft.client.gui.components.TabButton;
                    import net.minecraft.client.gui.layouts.FrameLayout;
                    import net.minecraft.client.gui.layouts.LinearLayout;
                    import net.minecraft.network.chat.Component;
                    public class TabNavigationBar extends AbstractWidget {
                        protected final FrameLayout layout = new FrameLayout();
                        private final TabManager tabManager;
                        protected final List<TabButton> tabButtons = new ArrayList<>();
                        public final String shape;
                        public final List<String> rows = new ArrayList<>();
                        protected TabNavigationBar(int x, int y, int width, int height, LinearLayout.Orientation orientation, int spacing,
                                TabManager manager, Map<Align, TabGroup> groups, Component name) {
                            super(x, y, width, height);
                            this.tabManager = manager;
                            this.shape = x + " " + y + " " + width + " " + height + " " + orientation + " " + spacing
                                    + " '" + name.getString() + "'";
                            // One row per group, in the order of the groups, each holding that group's buttons.
                            for (Map.Entry<Align, TabGroup> group : groups.entrySet()) {
                                LinearLayout row = new LinearLayout();
                                layout.addChild(row);
                                for (TabButton button : group.getValue().buttons) {
                                    tabButtons.add(button);
                                    row.addChild(button);
                                }
                                rows.add(group.getKey() + " " + group.getValue().titles);
                            }
                        }
                        public List<TabButton> children() { return tabButtons; }
                        public enum Align { LEFT_OR_TOP, CENTER, RIGHT_OR_BOTTOM }
                        public static final class TabGroup {
                            final List<TabButton> buttons = new ArrayList<>();
                            final List<String> titles = new ArrayList<>();
                            protected TabGroup() {}
                            public void add(TabButton button, Tab tab) {
                                buttons.add(button);
                                titles.add(((MenuTabBar.MenuTabButton) button).title.getString());
                            }
                        }
                    }"""),
            Map.entry("net/minecraft/client/gui/components/tabs/MenuTabBar.java", """
                    package net.minecraft.client.gui.components.tabs;
                    import java.util.Map;
                    import net.minecraft.client.gui.components.TabButton;
                    import net.minecraft.client.gui.layouts.LinearLayout;
                    import net.minecraft.network.chat.Component;
                    public class MenuTabBar extends TabNavigationBar {
                        public MenuTabBar(int x, int y, int width, int height, TabManager manager, Map<Align, TabGroup> groups, Component name) {
                            super(x, y, width, height, LinearLayout.Orientation.HORIZONTAL, 0, manager, groups, name);
                        }
                        public static Builder builder(TabManager manager, int width) { throw new UnsupportedOperationException(); }
                        public static class Builder {
                            public Builder addTab(Component title, Tab tab) { throw new UnsupportedOperationException(); }
                            public MenuTabBar build() { throw new UnsupportedOperationException(); }
                        }
                        public static class MenuTabButton extends TabButton {
                            final Component title;
                            public MenuTabButton(TabManager manager, Tab tab, int width, int height, Component title) {
                                super(manager, tab, width, height);
                                this.title = title;
                            }
                        }
                    }"""),
            // A tab as an old mod wrote it, naming itself through 26.3's getter.
            Map.entry("mod/NamedTab.java", """
                    package mod;
                    import net.minecraft.client.gui.components.tabs.Tab;
                    import net.minecraft.network.chat.Component;
                    public final class NamedTab implements Tab {
                        private final String name;
                        public NamedTab(String name) { this.name = name; }
                        public Component getTabTitle() { return Component.literal(name); }
                    }"""));

    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void reset() {
        RetromodVersion.TARGET_MC_VERSION = previousHost;
    }

    @Test
    void a261ScrollingBarIsAMenuTabBarWhoseAccessorMovesItsOwnRowOfTabs(@TempDir Path dir) throws Exception {
        Path out = compileHost(dir);
        RetromodTransformer t = host264(dir, out);
        t.setModSourceVersion("26.1");

        byte[] bar = t.transformClass(scrollingBar(), SCROLLING_BAR);
        ClassNode accessor = read(new MixinCompatibilityTransformer(t).fallBackMissingAccessors(barAccessor()));
        assertEquals(LegacyClientGui264.TAB_BARS + ".rowLayout", firstCall(method(accessor, "mod$getLayout")),
                "26.4's layout is a frame of rows, so the accessor reads the row of tabs instead");
        assertEquals(LegacyClientGui264.TAB_BARS + ".width", firstCall(method(accessor, "mod$getWidth")),
                "26.4's bar keeps its width in the widget it extends, which Mixin's accessor cannot reach");
        assertNotEquals(0, method(accessor, "mod$getTabManager").access & Opcodes.ACC_ABSTRACT, "a field 26.4 kept stays for Mixin");

        write(out, SCROLLING_BAR, bar);
        write(out, ACCESSOR, write(accessor));
        for (String rebuilt : List.of(LegacyClientGui264.TAB_BARS, LegacyClientGui264.TAB_BARS + "$OldBar",
                LegacyClientGui264.ROOT + "gui/components/tabs/LegacyTabs")) {
            write(out, rebuilt, RebuiltApiClasses.read(rebuilt));
        }
        try (URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            Class<?> manager = loader.loadClass("net.minecraft.client.gui.components.tabs.TabManager");
            Class<?> tab = loader.loadClass("mod.NamedTab");
            List<Object> tabs = List.of(tab.getConstructor(String.class).newInstance("General"),
                    tab.getConstructor(String.class).newInstance("Video"));
            Object built = loader.loadClass("mod.ScrollingBar").getConstructor(int.class, manager, Iterable.class)
                    .newInstance(300, manager.getConstructor().newInstance(), tabs);

            assertEquals("net.minecraft.client.gui.components.tabs.MenuTabBar", built.getClass().getSuperclass().getName());
            assertEquals("0 0 300 24 HORIZONTAL 0 ''", field(built, "shape"), "26.1's bar: at the top, full width and 24 high");
            assertEquals(List.of("LEFT_OR_TOP [General, Video]"), field(built, "rows"), "every tab at the start, titled as 26.1 did");

            Class<?> accessorType = loader.loadClass("mod.BarAccessor");
            Object row = accessorType.getMethod("mod$getLayout").invoke(built);
            List<Object> buttons = List.copyOf((List<?>) built.getClass().getMethod("children").invoke(built));
            assertEquals(buttons, children(row), "the row the accessor gives holds the bar's own buttons");
            assertEquals(300, accessorType.getMethod("mod$getWidth").invoke(built));

            // What YetAnotherConfigLib's arrangeElements and scrolling do with the row.
            for (Object button : buttons) button.getClass().getMethod("setWidth", int.class).invoke(button, 60);
            row.getClass().getMethod("arrangeElements").invoke(row);
            row.getClass().getMethod("setX", int.class).invoke(row, 28);
            assertEquals(List.of(28, 88), xs(buttons), "moving the row moves the buttons the bar draws");
            row.getClass().getMethod("setX", int.class).invoke(row, 18);
            assertEquals(List.of(18, 78), xs(buttons));
        }
    }

    // ---- The mod's classes, as a 26.1 mod built them ----

    /** YetAnotherConfigLib's scrolling bar: a subclass of 26.1's bar that its accessor mixin reaches. */
    private static byte[] scrollingBar() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, SCROLLING_BAR, null, BAR, new String[] {ACCESSOR});
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", OLD_BAR, null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ILOAD, 1);
        init.visitVarInsn(Opcodes.ALOAD, 2);
        init.visitVarInsn(Opcodes.ALOAD, 3);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, BAR, "<init>", OLD_BAR, false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** YetAnotherConfigLib's accessor of 26.1's bar: its row of tabs, its width, and its tab manager. */
    private static byte[] barAccessor() {
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE, ACCESSOR, null, "java/lang/Object", null);
        AnnotationVisitor mixin = cw.visitAnnotation(MIXIN, false);
        AnnotationVisitor targets = mixin.visitArray("value");
        targets.visit(null, Type.getObjectType(BAR));
        targets.visitEnd();
        mixin.visitEnd();
        accessor(cw, "mod$getLayout", "()" + ROW, "layout");
        accessor(cw, "mod$getWidth", "()I", "width");
        accessor(cw, "mod$getTabManager", "()" + MANAGER, "tabManager");
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void accessor(ClassWriter cw, String name, String desc, String field) {
        MethodVisitor method = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, desc, null, null);
        AnnotationVisitor annotation = method.visitAnnotation(ACCESSOR_ANNOTATION, true);
        annotation.visit("value", field);
        annotation.visitEnd();
        method.visitEnd();
    }

    // ---- Helpers ----

    /** Compiles the 26.4-shaped stand-ins into {@code out}, which the index and the class loader both read. */
    private static Path compileHost(Path dir) throws IOException {
        Path src = dir.resolve("src");
        Path out = dir.resolve("out");
        Files.createDirectories(out);
        List<String> args = new ArrayList<>(List.of("-d", out.toString()));
        for (Map.Entry<String, String> source : HOST.entrySet()) {
            Path file = src.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            args.add(file.toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "a JDK compiler");
        assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])), "stand-ins compile");
        return out;
    }

    /** A transformer with the 26.4 step registered over an index of the stand-ins, as the game registers it on a 26.4 host. */
    private static RetromodTransformer host264(Path dir, Path out) throws Exception {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        Path jar = dir.resolve("client-26.4.jar");
        try (JarOutputStream zip = new JarOutputStream(Files.newOutputStream(jar)); Stream<Path> files = Files.walk(out)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".class") && !out.relativize(f).startsWith("mod")).toList()) {
                zip.putNextEntry(new JarEntry(out.relativize(file).toString().replace('\\', '/')));
                zip.write(Files.readAllBytes(file));
                zip.closeEntry();
            }
        }
        java.lang.reflect.Constructor<RetromodTransformer> constructor = RetromodTransformer.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RetromodTransformer t = constructor.newInstance();
        t.initFuzzyResolver(jar);
        Mc26_3To26_4CoreMoves.register(t);
        return t;
    }

    private static void write(Path out, String name, byte[] bytes) throws IOException {
        Path file = out.resolve(name + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
    }

    private static byte[] write(ClassNode node) {
        ClassWriter cw = new ClassWriter(0);
        node.accept(cw);
        return cw.toByteArray();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(() -> new AssertionError("no " + name));
    }

    private static String firstCall(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) return call.owner + "." + call.name;
        }
        return null;
    }

    private static Object field(Object target, String name) throws ReflectiveOperationException {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                return type.getField(name).get(target);
            } catch (NoSuchFieldException e) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static List<Object> children(Object layout) throws ReflectiveOperationException {
        List<Object> children = new ArrayList<>();
        java.util.function.Consumer<Object> collect = children::add;
        layout.getClass().getMethod("visitChildren", java.util.function.Consumer.class).invoke(layout, collect);
        return children;
    }

    private static List<Object> xs(List<Object> buttons) throws ReflectiveOperationException {
        List<Object> xs = new ArrayList<>();
        for (Object button : buttons) xs.add(button.getClass().getMethod("getX").invoke(button));
        return xs;
    }
}
