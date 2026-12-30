/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.ToolProvider;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 26.1 code built on the buffer source 26.2 removed: a subclass, its accessors, and the GUI classes that took one. */
class LegacyBufferSourceStandInTest {

    private static final String RENDER = "net/minecraft/client/renderer/";
    private static final String GUI = "net/minecraft/client/gui/render/";

    /** Types both hosts share. */
    private static final Map<String, String> SHARED = Map.of(
            "com/mojang/blaze3d/vertex/ByteBufferBuilder.java", "package com.mojang.blaze3d.vertex; public class ByteBufferBuilder {"
                    + " public ByteBufferBuilder(int capacity) {} }",
            "com/mojang/blaze3d/vertex/VertexConsumer.java", "package com.mojang.blaze3d.vertex; public interface VertexConsumer {}",
            RENDER + "rendertype/RenderType.java", "package net.minecraft.client.renderer.rendertype; public class RenderType {}",
            RENDER + "state/gui/GuiRenderState.java", "package net.minecraft.client.renderer.state.gui; public class GuiRenderState {}",
            RENDER + "SubmitNodeCollector.java", "package net.minecraft.client.renderer; public interface SubmitNodeCollector {}",
            RENDER + "feature/FeatureRenderDispatcher.java", "package net.minecraft.client.renderer.feature; public class FeatureRenderDispatcher {}");

    /** 26.1: the buffer source, and GUI classes that take it. */
    private static final Map<String, String> OLD_HOST = Map.of(
            RENDER + "MultiBufferSource.java", "package net.minecraft.client.renderer;"
                    + " import com.mojang.blaze3d.vertex.*; import net.minecraft.client.renderer.rendertype.RenderType;"
                    + " public interface MultiBufferSource { VertexConsumer getBuffer(RenderType type);"
                    + " class BufferSource implements MultiBufferSource {"
                    + "  protected final ByteBufferBuilder sharedBuffer; protected final java.util.SequencedMap<RenderType, ByteBufferBuilder> fixedBuffers;"
                    + "  protected BufferSource(ByteBufferBuilder shared, java.util.SequencedMap<RenderType, ByteBufferBuilder> fixed) { sharedBuffer = shared; fixedBuffers = fixed; }"
                    + "  public VertexConsumer getBuffer(RenderType type) { return null; } } }",
            GUI + "GuiRenderer.java", "package net.minecraft.client.gui.render; import net.minecraft.client.renderer.*;"
                    + " public class GuiRenderer { public GuiRenderer(net.minecraft.client.renderer.state.gui.GuiRenderState state,"
                    + " MultiBufferSource.BufferSource source, SubmitNodeCollector collector,"
                    + " net.minecraft.client.renderer.feature.FeatureRenderDispatcher dispatcher, java.util.List<Object> pips) {} }",
            GUI + "GuiItemAtlas.java", "package net.minecraft.client.gui.render; import net.minecraft.client.renderer.*;"
                    + " public class GuiItemAtlas { public GuiItemAtlas(SubmitNodeCollector collector,"
                    + " net.minecraft.client.renderer.feature.FeatureRenderDispatcher dispatcher, MultiBufferSource.BufferSource source, int width, int height) {} }");

    /** 26.4: no buffer source; the GUI classes build their own and keep what they are given. */
    private static final Map<String, String> NEW_HOST = Map.of(
            GUI + "GuiRenderer.java", "package net.minecraft.client.gui.render;"
                    + " public class GuiRenderer { public final Object state, dispatcher, pips;"
                    + " public GuiRenderer(net.minecraft.client.renderer.state.gui.GuiRenderState state,"
                    + " net.minecraft.client.renderer.feature.FeatureRenderDispatcher dispatcher, java.util.List<Object> pips) {"
                    + " this.state = state; this.dispatcher = dispatcher; this.pips = pips; } }",
            GUI + "GuiItemAtlas.java", "package net.minecraft.client.gui.render;"
                    + " public class GuiItemAtlas { public final Object dispatcher; public final int width, height;"
                    + " public GuiItemAtlas(net.minecraft.client.renderer.feature.FeatureRenderDispatcher dispatcher, int width, int height) {"
                    + " this.dispatcher = dispatcher; this.width = width; this.height = height; } }");

    /** Patchouli's ghost buffers, owo-lib's GUI renderer, and ImmediatelyFast's item atlas, cut down to the calls that matter. */
    private static final Map<String, String> MOD = Map.of(
            "test/buffers/GhostBuffers.java", "package test.buffers; import com.mojang.blaze3d.vertex.ByteBufferBuilder;"
                    + " import net.minecraft.client.renderer.rendertype.RenderType;"
                    + " public class GhostBuffers extends net.minecraft.client.renderer.MultiBufferSource.BufferSource {"
                    + " public GhostBuffers(ByteBufferBuilder shared, java.util.SequencedMap<RenderType, ByteBufferBuilder> fixed) { super(shared, fixed); }"
                    + " public ByteBufferBuilder shared() { return sharedBuffer; }"
                    + " public java.util.SequencedMap<RenderType, ByteBufferBuilder> fixed() { return fixedBuffers; } }",
            "test/buffers/ModGui.java", "package test.buffers; import net.minecraft.client.renderer.*;"
                    + " public class ModGui extends net.minecraft.client.gui.render.GuiRenderer {"
                    + " public ModGui(net.minecraft.client.renderer.state.gui.GuiRenderState state, MultiBufferSource.BufferSource source,"
                    + " SubmitNodeCollector collector, net.minecraft.client.renderer.feature.FeatureRenderDispatcher dispatcher, java.util.List<Object> pips) {"
                    + " super(state, source, collector, dispatcher, pips); } }",
            "test/buffers/ModAtlas.java", "package test.buffers; import net.minecraft.client.renderer.*;"
                    + " public class ModAtlas extends net.minecraft.client.gui.render.GuiItemAtlas {"
                    + " public ModAtlas(SubmitNodeCollector collector, net.minecraft.client.renderer.feature.FeatureRenderDispatcher dispatcher,"
                    + " MultiBufferSource.BufferSource source, int width, int height) { super(collector, dispatcher, source, width, height); } }");

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void reset() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("a subclass of the old buffer source constructs on the stand-in and reads back the buffers it passed")
    void oldSubclassKeepsItsBuffers(@TempDir Path dir) throws Exception {
        BridgeHarness.Run run = run(dir);
        Object shared = run.loadClass("com.mojang.blaze3d.vertex.ByteBufferBuilder").getConstructor(int.class).newInstance(256);
        Map<Object, Object> fixed = new LinkedHashMap<>();
        Class<?> ghosts = run.loadClass("test.buffers.GhostBuffers");

        Object buffers = ghosts.getConstructors()[0].newInstance(shared, fixed);

        assertSame(shared, ghosts.getMethod("shared").invoke(buffers), "26.1 kept the shared buffer in a protected field");
        assertSame(fixed, ghosts.getMethod("fixed").invoke(buffers), "and the fixed buffers in another");
        assertEquals(RenderBufferSynthetics.BS.replace('/', '.'), ghosts.getSuperclass().getName());
    }

    @Test
    @DisplayName("a GUI renderer or item atlas subclass passes the host's constructor what it still takes")
    void guiClassesDropTheBufferSource(@TempDir Path dir) throws Exception {
        BridgeHarness.Run run = run(dir);
        Object state = run.loadClass(RENDER.replace('/', '.') + "state.gui.GuiRenderState").getConstructor().newInstance();
        Object dispatcher = run.loadClass(RENDER.replace('/', '.') + "feature.FeatureRenderDispatcher").getConstructor().newInstance();
        List<Object> pips = List.of("pip");

        Object gui = run.loadClass("test.buffers.ModGui").getConstructors()[0].newInstance(state, null, null, dispatcher, pips);
        Object atlas = run.loadClass("test.buffers.ModAtlas").getConstructors()[0].newInstance(null, dispatcher, null, 64, 32);

        assertSame(state, field(gui, "state"));
        assertSame(dispatcher, field(gui, "dispatcher"));
        assertSame(pips, field(gui, "pips"));
        assertSame(dispatcher, field(atlas, "dispatcher"));
        assertEquals(64, field(atlas, "width"));
        assertEquals(32, field(atlas, "height"));
    }

    /** The mod compiled against 26.1, translated for 26.4.1, in a loader over the 26.4 stand-ins. */
    private BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> compiled = compile(dir.resolve("old"), with(SHARED, OLD_HOST, MOD));
        Map<String, byte[]> mod = BridgeHarness.transform("26.4.1", RenderBufferSynthetics::register, BridgeHarness.only(compiled, "test/"));
        Map<String, byte[]> host = compile(dir.resolve("new"), with(SHARED, NEW_HOST, Map.of()));
        return new BridgeHarness.Run(host, mod);
    }

    // SequencedMap, which the old constructor takes, is a Java 21 type.
    private static Map<String, byte[]> compile(Path dir, Map<String, String> sources) throws Exception {
        Path src = dir.resolve("src");
        Path out = dir.resolve("out");
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "--release", "21", "-nowarn"));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = src.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            args.add(file.toString());
        }
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(new String[0])), "the stand-ins must compile");
        Map<String, byte[]> classes = new HashMap<>();
        try (var files = Files.walk(out)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".class"))::iterator) {
                String name = out.relativize(file).toString().replace(java.io.File.separatorChar, '/');
                classes.put(name.substring(0, name.length() - ".class".length()), Files.readAllBytes(file));
            }
        }
        return classes;
    }

    @SafeVarargs
    private static Map<String, String> with(Map<String, String>... parts) {
        Map<String, String> all = new HashMap<>();
        for (Map<String, String> part : parts) all.putAll(part);
        return all;
    }

    private static Object field(Object owner, String name) throws Exception {
        return owner.getClass().getField(name).get(owner);
    }
}
