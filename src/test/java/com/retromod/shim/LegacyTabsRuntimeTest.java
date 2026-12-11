/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** The rebuilt tab title reader runs on the private, package-private and anonymous tab classes mods write. */
class LegacyTabsRuntimeTest {

    private static final String TABS = "com/retromod/legacyapi/minecraft/client/gui/components/tabs/LegacyTabs";

    // 26.4-shaped stand-ins for the game types the reader names, and a mod with the usual tab classes.
    private static final Map<String, String> SOURCES = Map.of(
            "net/minecraft/network/chat/Component.java", """
                    package net.minecraft.network.chat;
                    public interface Component {
                        static MutableComponent empty() { return literal(""); }
                        static MutableComponent literal(String text) {
                            return new MutableComponent() { @Override public String toString() { return text; } };
                        }
                    }""",
            "net/minecraft/network/chat/MutableComponent.java", """
                    package net.minecraft.network.chat;
                    public interface MutableComponent extends Component {}""",
            "net/minecraft/client/gui/components/tabs/Tab.java", """
                    package net.minecraft.client.gui.components.tabs;
                    public interface Tab {}""",
            "net/minecraft/client/gui/components/tabs/GridLayoutTab.java", """
                    package net.minecraft.client.gui.components.tabs;
                    public class GridLayoutTab implements Tab {}""",
            "net/minecraft/client/gui/components/tabs/MenuTabBar.java", """
                    package net.minecraft.client.gui.components.tabs;
                    public class MenuTabBar {
                        public static class Builder {
                            public Builder addTab(net.minecraft.network.chat.Component title, Tab tab) { return this; }
                        }
                    }""",
            "mod/ModTabs.java", """
                    package mod;
                    import net.minecraft.client.gui.components.tabs.Tab;
                    import net.minecraft.network.chat.Component;
                    public final class ModTabs {
                        public static Tab computed() { return new Computed(); }
                        public static Tab anonymous() { return new Tab() {}; }
                        static final class Computed implements Tab {
                            public Component getTabTitle() { return Component.literal("computed"); }
                        }
                    }""");

    @Test
    void aPackagePrivateTabAnswersItsOwnTitle(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir)) {
            Class<?> tabs = loader.loadClass(TABS.replace('/', '.'));
            Object tab = loader.loadClass("mod.ModTabs").getMethod("computed").invoke(null);
            assertEquals("computed", title(tabs, tab),
                    "a tab class the reader's package cannot see still answers through its public getter");
        }
    }

    @Test
    void aTabWithoutAGetterAnswersTheTitleItWasBuiltWith(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir)) {
            Class<?> tabs = loader.loadClass(TABS.replace('/', '.'));
            Class<?> component = loader.loadClass("net.minecraft.network.chat.Component");
            Class<?> tabType = loader.loadClass("net.minecraft.client.gui.components.tabs.Tab");
            Object anonymous = loader.loadClass("mod.ModTabs").getMethod("anonymous").invoke(null);
            assertEquals("", title(tabs, anonymous), "an unnamed tab without a stashed title reads as empty");

            Object built = loader.loadClass("mod.ModTabs").getMethod("anonymous").invoke(null);
            Object stashed = component.getMethod("literal", String.class).invoke(null, "stashed");
            tabs.getMethod("stashTitle", component).invoke(null, stashed);
            tabs.getMethod("claimTitle", tabType).invoke(null, built);
            assertEquals("stashed", title(tabs, built), "the title passed to super(title) is the one read back");
        }
    }

    @Test
    void anOldGridTabBuiltWithATitleAnswersIt(@TempDir Path dir) throws Exception {
        try (URLClassLoader loader = load(dir)) {
            Class<?> tabs = loader.loadClass(TABS.replace('/', '.'));
            Class<?> component = loader.loadClass("net.minecraft.network.chat.Component");
            Object title = component.getMethod("literal", String.class).invoke(null, "general");

            // new GridLayoutTab(title) becomes this call on 26.4, whose tab takes no title.
            Object tab = tabs.getMethod("gridTab", component).invoke(null, title);

            assertEquals("general", title(tabs, tab), "the tab bar reads the title the old constructor was given");
        }
    }

    private static String title(Class<?> tabs, Object tab) throws Exception {
        Method title = null;
        for (Method method : tabs.getMethods()) {
            if (method.getName().equals("title")) title = method;
        }
        assertNotNull(title, "LegacyTabs.title");
        return String.valueOf(title.invoke(null, tab));
    }

    // Compiles the stand-ins and loads them with the rebuilt reader in one loader, as a mod jar would hold them.
    private static URLClassLoader load(Path dir) throws Exception {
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
        try (InputStream in = LegacyTabsRuntimeTest.class.getClassLoader().getResourceAsStream(TABS + ".class")) {
            assertNotNull(in, "the rebuilt LegacyTabs class is on the test classpath");
            Path copy = out.resolve(TABS + ".class");
            Files.createDirectories(copy.getParent());
            Files.write(copy, in.readAllBytes());
        }
        return new URLClassLoader(new URL[] {out.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }
}
