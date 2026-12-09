/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static com.retromod.shim.common.BridgeHarness.*;
import static org.junit.jupiter.api.Assertions.*;

/** An old option over a mod's own enum, a game enum, or any other value shows a caption on a host without OptionEnum. */
class LegacyOptionEnumsTest {

    private static final String COMPONENT = "package net.minecraft.network.chat; public interface Component {"
            + " static MutableComponent literal(String s) { return new MutableComponent(\"literal:\" + s); }"
            + " static MutableComponent translatable(String k) { return new MutableComponent(\"key:\" + k); } }";
    private static final String MUTABLE = "package net.minecraft.network.chat; public final class MutableComponent implements Component {"
            + " private final String text; public MutableComponent(String text) { this.text = text; }"
            + " public String toString() { return text; } }";

    @TempDir
    Path dir;

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
    }

    @Test
    @DisplayName("forOptionEnum shows a mod enum by its key, a game enum by its own caption, and anything else by its name")
    void everyValueGetsACaption() throws Exception {
        Map<String, byte[]> mod = only(compile(dir.resolve("old"), oldShape()), "mod/");
        Map<String, byte[]> host = compile(dir.resolve("new"), newShape());
        Map<String, ClassNode> nodes = new HashMap<>();
        host.forEach((name, bytes) -> nodes.put(name, node(bytes)));

        Map<String, byte[]> transformed = transform("26.3", t -> LegacyLinkGapsBridge.register(t, nodes::get), mod);

        ClassLoader run = new Run(host, transformed);
        Class<?> screen = run.loadClass("mod.ModeScreen");
        Object modValue = run.loadClass("mod.Mode").getEnumConstants()[0];
        Object gameValue = run.loadClass("net.minecraft.client.CloudStatus").getEnumConstants()[0];
        var caption = screen.getMethod("caption", Object.class);
        assertEquals("key:options.mode.fast", caption.invoke(null, modValue).toString(), "a mod's own option enum");
        assertEquals("literal:Fancy clouds", caption.invoke(null, gameValue).toString(),
                "a game enum that implemented the old interface, which used to throw ClassCastException");
        assertEquals("literal:plain", caption.invoke(null, "plain").toString(), "a value with no caption at all");
    }

    /** The 1.21.1 shape the mod was built on, where OptionEnum and forOptionEnum still exist. */
    private static Map<String, String> oldShape() {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/network/chat/Component.java", COMPONENT);
        sources.put("net/minecraft/network/chat/MutableComponent.java", MUTABLE);
        sources.put("net/minecraft/util/OptionEnum.java", "package net.minecraft.util; import net.minecraft.network.chat.Component;"
                + " public interface OptionEnum { int getId(); String getKey();"
                + " default Component getCaption() { return Component.translatable(getKey()); } }");
        sources.put("net/minecraft/client/OptionInstance.java", "package net.minecraft.client; import net.minecraft.network.chat.Component;"
                + " public final class OptionInstance<T> { public interface CaptionBasedToString<T> { Component toString(Component c, T v); }"
                + " public static <T extends net.minecraft.util.OptionEnum> CaptionBasedToString<T> forOptionEnum() { return null; } }");
        sources.put("mod/Mode.java", "package mod; public enum Mode implements net.minecraft.util.OptionEnum { FAST;"
                + " public int getId() { return 0; } public String getKey() { return \"options.mode.fast\"; } }");
        sources.put("mod/ModeScreen.java", "package mod; import net.minecraft.client.OptionInstance; import net.minecraft.network.chat.Component;"
                + " public class ModeScreen { @SuppressWarnings({\"unchecked\", \"rawtypes\"}) public static Component caption(Object value) {"
                + " OptionInstance.CaptionBasedToString captions = OptionInstance.forOptionEnum(); return captions.toString(null, value); } }");
        return sources;
    }

    /** The 26.3 shape: no OptionEnum, and a game enum with a caption of its own. */
    private static Map<String, String> newShape() {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/network/chat/Component.java", COMPONENT);
        sources.put("net/minecraft/network/chat/MutableComponent.java", MUTABLE);
        sources.put("net/minecraft/client/OptionInstance.java", "package net.minecraft.client; import net.minecraft.network.chat.Component;"
                + " public final class OptionInstance<T> { public interface CaptionBasedToString<T> { Component toString(Component c, T v); } }");
        sources.put("net/minecraft/client/CloudStatus.java", "package net.minecraft.client; import net.minecraft.network.chat.Component;"
                + " public enum CloudStatus { FANCY; public Component caption() { return Component.literal(\"Fancy clouds\"); } }");
        sources.put("net/minecraft/client/Minecraft.java", "package net.minecraft.client; public class Minecraft {}");
        sources.put("net/minecraft/world/entity/Entity.java", "package net.minecraft.world.entity; public class Entity {}");
        return sources;
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
