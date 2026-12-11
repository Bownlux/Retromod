/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.shim.common.Mc26_3To26_4CoreMoves;
import com.retromod.shim.common.RebuiltApiClasses;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rebuilt render pass helpers, as a 26.4 host embeds them, give 26.3 calls the layouts, subpasses and stages 26.4 asks for. */
class LegacyRenderPipelines264RuntimeTest {

    private static final String RENDERER = RebuiltApiClasses.ROOT + "minecraft/client/renderer/";
    private static final String PASSES = RENDERER + "LegacyRenderPasses";
    private static final String PIPELINES = RENDERER + "LegacyRenderPipelines";
    private static final String DESCRIPTORS = RENDERER + "LegacyRenderPassDescriptors";
    private static final String OIT_SET = RENDERER + "oit/LegacyOitPipelineSet";
    private static final String SNIPPETS = RENDERER + "LegacyPipelineSnippets";
    private static final String GPU_FORMAT = "com/mojang/renderpearl/api/GpuFormat";

    @TempDir
    static Path standIns;
    private static Map<String, byte[]> host;

    private final RetromodTransformer transformer = RetromodTransformer.getInstance();
    private final String previousHost = RetromodVersion.TARGET_MC_VERSION;
    private Map<String, byte[]> helpers;

    @BeforeAll
    static void compileHost() throws Exception {
        host = compile(standIns, host264());
    }

    @BeforeEach
    void embedHelpersFor264() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        transformer.clearRedirectsForTesting();
        Mc26_3To26_4CoreMoves.register(transformer);
        // The helpers after the 26.4 host-code rewrite, as a translated jar carries them.
        helpers = new HashMap<>();
        transformer.getSyntheticClassesForHost().forEach((name, bytes) -> {
            if (name.startsWith(RENDERER)) helpers.put(name, bytes);
        });
        assertNotNull(helpers.get(PASSES), "26.4 embeds the render pass helper");
        assertNotNull(helpers.get(SNIPPETS), "26.4 embeds the rebuilt snippets");
    }

    @AfterEach
    void reset() {
        RetromodVersion.TARGET_MC_VERSION = previousHost;
        transformer.clearRedirectsForTesting();
    }

    @Test
    void aPassOverAColorAndDepthTextureGetsOneSubpassLayoutOfTheirFormats() throws Throwable {
        Loader mod = modCopy();
        Object encoder = mod.newInstance("test/Encoder");
        Object color = mod.newInstance("test/View", mod.constant("com/mojang/renderpearl/api/GpuFormat", "RGBA8_UNORM"));
        Object depth = mod.newInstance("test/View", mod.constant("com/mojang/renderpearl/api/GpuFormat", "D32_FLOAT"));
        Supplier<String> label = () -> "mymod pass";

        Object pass = mod.call(PASSES, "createRenderPass", encoder, label, color, Optional.empty(), depth, OptionalDouble.empty());
        assertNotNull(pass);
        Object layout = mod.read(encoder, "lastLayout");
        assertEquals("[RGBA8_UNORM, D32_FLOAT]", mod.read(layout, "formats").toString(), "color first, then depth");
        mod.call(PASSES, "createRenderPass", encoder, label, color, Optional.empty(), depth, OptionalDouble.empty());
        assertSame(layout, mod.read(encoder, "lastLayout"), "one layout per format list, so compiled pipelines are shared");
        mod.call(PASSES, "createRenderPass", encoder, label, color, Optional.empty());
        assertEquals("[RGBA8_UNORM]", mod.read(mod.read(encoder, "lastLayout"), "formats").toString(), "a color-only pass");
    }

    @Test
    void aPipelineCompiledBeforeThePassIsCompiledForTheSubpassOfThePassThatSetsIt() throws Throwable {
        Loader mod = modCopy();
        Object pipeline = mod.newInstance("com/mojang/blaze3d/pipeline/RenderPipeline", "mymod:glow");
        Object pending = mod.call(PASSES, "getCompiledPipeline", pipeline);
        Object pass = mod.newInstance("test/Pass", mod.call("com/mojang/renderpearl/api/pipeline/RenderPassLayout", "simple", "oit",
                mod.constant("com/mojang/renderpearl/api/GpuFormat", "RGBA8_UNORM"), formats(mod)));

        mod.call(PASSES, "setPipeline", pass, pending);
        Object compiled = mod.read(pass, "pipeline");
        assertEquals("test.Compiled", compiled.getClass().getName(), "the pass gets a pipeline the host compiled");
        assertSame(pipeline, mod.read(compiled, "pipeline"));
        assertSame(mod.call(pass, "activeSubpass"), mod.read(compiled, "subpass"), "compiled for the pass's own subpass");

        // A pipeline the host compiled itself goes to the pass unchanged.
        mod.call(PASSES, "setPipeline", pass, compiled);
        assertSame(compiled, mod.read(pass, "pipeline"));
    }

    @Test
    void anOldTransparencySetBuildsEachStageFromTheBaseTheStageSnippetAndTheModifier() throws Throwable {
        Loader mod = modCopy();
        Object base = mod.call("com/mojang/blaze3d/pipeline/RenderPipeline", "builder", snippets(mod));
        Object builder = mod.call(OIT_SET, "builder", "mymod", base);
        mod.call(builder, "withoutDepthTest");
        Object set = mod.call(builder, "build");

        Object depthBounds = mod.call(set, "depthBoundsPipeline");
        assertEquals("pipeline/oit_depth_bounds_mymod", mod.read(depthBounds, "location"));
        assertEquals("[base, oit_depth_bounds]", mod.read(depthBounds, "snippets").toString());
        assertEquals(Boolean.TRUE, mod.read(depthBounds, "depthCleared"), "withoutDepthTest reaches every stage");
        assertEquals("[base, oit_accumulate]", mod.read(mod.call(set, "accumulatePipeline"), "snippets").toString());
        Object stage = mod.constant("net/minecraft/client/renderer/oit/OitStage", "TRANSMITTANCE");
        assertSame(mod.call(set, "transmittancePipeline"), mod.call(set, "getPipeline", stage));
    }

    @Test
    void settingASetOnARenderSetupAnswersItsStagesAndKeepsThePlainPipeline() throws Throwable {
        Loader mod = modCopy();
        Object plain = mod.newInstance("com/mojang/blaze3d/pipeline/RenderPipeline", "plain");
        Object setupBuilder = mod.newInstance("net/minecraft/client/renderer/rendertype/RenderSetup$RenderSetupBuilder",
                (Function<Object, Object>) stage -> plain);
        Object a = mod.newInstance("com/mojang/blaze3d/pipeline/RenderPipeline", "a");
        Object b = mod.newInstance("com/mojang/blaze3d/pipeline/RenderPipeline", "b");
        Object c = mod.newInstance("com/mojang/blaze3d/pipeline/RenderPipeline", "c");
        Object set = mod.newInstance(OIT_SET, a, b, c);

        assertSame(setupBuilder, mod.call(PIPELINES, "setOitPipelines", setupBuilder, set));
        Field field = setupBuilder.getClass().getDeclaredField("pipelineProvider");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        Function<Object, Object> provider = (Function<Object, Object>) field.get(setupBuilder);
        assertSame(plain, provider.apply(null), "a plain draw keeps the builder's pipeline");
        assertSame(c, provider.apply(mod.constant("net/minecraft/client/renderer/oit/OitStage", "ACCUMULATE")));
        assertSame(a, provider.apply(mod.constant("net/minecraft/client/renderer/oit/OitStage", "DEPTH_BOUNDS")));
    }

    @Test
    void anOldDescriptorBuilderMakesItsLayoutFromTheAttachmentsWhenItBuilds() throws Throwable {
        Loader mod = modCopy();
        Object color = mod.newInstance("test/View", mod.constant("com/mojang/renderpearl/api/GpuFormat", "RGBA8_UNORM"));
        Object depth = mod.newInstance("test/View", mod.constant("com/mojang/renderpearl/api/GpuFormat", "D32_FLOAT"));
        Object clear = mod.newInstance("test/Color");
        Supplier<String> label = () -> "mymod";

        Object builder = mod.call(DESCRIPTORS, "builder", label);
        assertSame(builder, mod.call(DESCRIPTORS, "withColorAttachment", builder, color, Optional.of(clear)));
        mod.call(DESCRIPTORS, "withDepthAttachment", builder, depth, OptionalDouble.of(1.0));
        Object descriptor = mod.call(DESCRIPTORS, "build", builder);

        assertEquals("[RGBA8_UNORM, D32_FLOAT]", mod.read(mod.read(descriptor, "layout"), "formats").toString());
        assertEquals("[color clear, depth 1.0]", mod.read(descriptor, "attachments").toString(),
                "each attachment keeps its clear value, in layout order");
    }

    @Test
    void anOldDrawListBindsEachDrawsOwnBuffersBeforeDrawingIt() throws Throwable {
        Loader mod = modCopy();
        Object pass = mod.newInstance("test/Pass", mod.call("com/mojang/renderpearl/api/pipeline/RenderPassLayout", "simple", "main",
                mod.constant("com/mojang/renderpearl/api/GpuFormat", "RGBA8_UNORM"), formats(mod)));
        Object vertices = mod.newInstance("test/Buffer", "vertices");
        Object shared = mod.newInstance("test/Buffer", "shared indices");
        Object type = mod.constant("com/mojang/renderpearl/api/pipeline/IndexType", "INT");
        List<Object> uploads = new ArrayList<>();
        java.util.function.BiConsumer<Object, Object> uploader = (data, upload) -> uploads.add(data);

        Object draw = mod.call(PASSES, "draw", 2, vertices, null, null, 0, 6, 0, uploader);
        mod.call(PASSES, "drawMultipleIndexed", pass, List.of(draw), shared, type, List.of(), "frame");

        assertEquals("[vertex 2 vertices, index shared indices INT, draw 1]", mod.read(pass, "log").toString(),
                "a draw with no index buffer of its own uses the list's");
        assertEquals(List.of("frame"), uploads, "the mod's uploader still runs");
    }

    @Test
    void rebuiltSnippetsKeep26_3sShaderDefinesAndTheirValues() throws Throwable {
        Loader mod = modCopy();
        // Each 26.3 snippet's defines as 26.3's RenderPipelines built them, and the define 26.4's text shader needs for fog and light.
        Map<String, String> expected = Map.of(
                "energySwirl", "{ALPHA_CUTOUT=0.1} [APPLY_TEXTURE_MATRIX, EMISSIVE, NO_CARDINAL_LIGHTING, NO_OVERLAY]",
                "oitEntity", "{ALPHA_CUTOUT=0.1} []",
                "entityEmissive", "{} [EMISSIVE]",
                "eyes", "{} [EMISSIVE, NO_CARDINAL_LIGHTING, NO_OVERLAY]",
                "worldText", "{} [AFFECTED_BY_FOG_AND_LIGHT]");

        List<String> built = new ArrayList<>();
        for (Method method : mod.type(SNIPPETS).getDeclaredMethods()) {
            if (!Modifier.isPublic(method.getModifiers()) || method.getParameterCount() != 0) continue;
            Object snippet = mod.call(SNIPPETS, method.getName());
            String defines = mod.read(snippet, "values") + " " + mod.read(snippet, "flags");
            assertEquals(expected.getOrDefault(method.getName(), "{} []"), defines,
                    method.getName() + ": a valued define written as a flag leaves the shader without its value and it fails to compile");
            built.add(method.getName());
        }
        assertTrue(built.containsAll(expected.keySet()), "every snippet with defines was built: " + built);
    }

    @Test
    void aCachedPipelineThatDoesNotCompileIsNullAndOneThatFailsOnItsPassIsNamed() throws Throwable {
        Loader mod = modCopy();
        Object cache = mod.newInstance("com/mojang/blaze3d/pipeline/PipelineCache");
        @SuppressWarnings("unchecked")
        Set<Object> refused = (Set<Object>) mod.read(cache, "refused");
        Object broken = mod.newInstance("com/mojang/blaze3d/pipeline/RenderPipeline", "mymod:broken");
        refused.add(broken);
        assertNull(mod.call(PASSES, "get", cache, broken), "26.3 answered null for a pipeline that does not compile");

        // A pipeline that compiles for the main target but not for the layout of the pass that sets it.
        Object glow = mod.newInstance("com/mojang/blaze3d/pipeline/RenderPipeline", "mymod:glow");
        Object pending = mod.call(PASSES, "get", cache, glow);
        assertNotNull(pending);
        Object pass = mod.newInstance("test/Pass", mod.call("com/mojang/renderpearl/api/pipeline/RenderPassLayout", "simple", "oit",
                mod.constant(GPU_FORMAT, "RGBA8_UNORM"), formats(mod)));
        refused.add(mod.call(pass, "activeSubpass"));
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> mod.call(PASSES, "setPipeline", pass, pending));
        assertTrue(failure.getMessage().contains("mymod:glow"), "the error names the pipeline: " + failure.getMessage());
        assertNull(mod.read(pass, "pipeline"), "no null pipeline reaches the pass");
    }

    @Test
    void aColorTargetKeepsTheFormatItsOwnOldConstructorCallGave() throws Throwable {
        Loader mod = modCopy();
        Object r8 = mod.constant(GPU_FORMAT, "R8_UNORM");
        Object rgba16 = mod.constant(GPU_FORMAT, "RGBA16_FLOAT");
        Object mask = mod.call(PIPELINES, "colorTargetState", Optional.empty(), r8, 15);
        Object hdr = mod.call(PIPELINES, "colorTargetState", Optional.empty(), rgba16, 15);
        Object vanilla = mod.newInstance("com/mojang/renderpearl/api/pipeline/ColorTargetState", Optional.empty(), 15);
        assertEquals(mask, vanilla, "26.4's states compare equal by blend and write mask");

        assertSame(r8, mod.call(PIPELINES, "format", mask));
        assertSame(rgba16, mod.call(PIPELINES, "format", hdr), "a state equal by value keeps its own format");
        assertSame(mod.constant(GPU_FORMAT, "RGBA8_UNORM"), mod.call(PIPELINES, "format", vanilla),
                "a state no 26.3 call made reads the main target's format");
    }

    private static Object formats(Loader mod) throws Exception {
        return java.lang.reflect.Array.newInstance(mod.type("com/mojang/renderpearl/api/GpuFormat"), 0);
    }

    private static Object snippets(Loader mod) throws Exception {
        Object array = java.lang.reflect.Array.newInstance(mod.type("com/mojang/blaze3d/pipeline/RenderPipeline$Snippet"), 1);
        java.lang.reflect.Array.set(array, 0, mod.newInstance("com/mojang/blaze3d/pipeline/RenderPipeline$Snippet", "base"));
        return array;
    }

    private Loader modCopy() {
        return new Loader(new Loader(LegacyRenderPipelines264RuntimeTest.class.getClassLoader(), host), helpers);
    }

    /** Stand-ins for the 26.4 render API members the helpers call, recording what they were given. */
    private static Map<String, String> host264() {
        Map<String, String> s = new HashMap<>();
        s.put("com/mojang/renderpearl/util/UncheckedAutoCloseable.java", """
                package com.mojang.renderpearl.util;
                public interface UncheckedAutoCloseable extends AutoCloseable { @Override void close(); }""");
        s.put("org/joml/Vector4fc.java", "package org.joml; public interface Vector4fc {}");
        s.put("com/mojang/renderpearl/api/GpuFormat.java", """
                package com.mojang.renderpearl.api;
                public enum GpuFormat { R8_UNORM, RGBA8_UNORM, RGBA16_FLOAT, D32_FLOAT }""");
        s.put("com/mojang/renderpearl/api/textures/GpuTexture.java", """
                package com.mojang.renderpearl.api.textures;
                public interface GpuTexture extends com.mojang.renderpearl.util.UncheckedAutoCloseable {
                    com.mojang.renderpearl.api.GpuFormat getFormat();
                }""");
        s.put("com/mojang/renderpearl/api/textures/GpuTextureView.java", """
                package com.mojang.renderpearl.api.textures;
                public interface GpuTextureView extends com.mojang.renderpearl.util.UncheckedAutoCloseable {
                    GpuTexture texture();
                }""");
        s.put("com/mojang/renderpearl/api/pipeline/RenderPassLayout.java", """
                package com.mojang.renderpearl.api.pipeline;
                import com.mojang.renderpearl.api.GpuFormat;
                import java.util.*;
                public class RenderPassLayout {
                    public static final int MAX_COLOR_ATTACHMENTS = 8;
                    public final List<GpuFormat> formats = new ArrayList<>();
                    private final Subpass subpass = new Subpass();
                    public static RenderPassLayout simple(String name, GpuFormat first, GpuFormat... more) {
                        RenderPassLayout layout = new RenderPassLayout();
                        layout.formats.add(first);
                        layout.formats.addAll(Arrays.asList(more));
                        return layout;
                    }
                    public Subpass subpass(int index) { return subpass; }
                    public static class Subpass {}
                }""");
        s.put("com/mojang/renderpearl/api/pipeline/CompiledRenderPipeline.java", """
                package com.mojang.renderpearl.api.pipeline;
                public interface CompiledRenderPipeline extends com.mojang.renderpearl.util.UncheckedAutoCloseable {
                    boolean isClosed();
                }""");
        s.put("com/mojang/renderpearl/api/pipeline/IndexType.java", "package com.mojang.renderpearl.api.pipeline; public enum IndexType { INT }");
        s.put("com/mojang/renderpearl/api/buffers/GpuBufferSlice.java", """
                package com.mojang.renderpearl.api.buffers;
                public final class GpuBufferSlice {
                    public final GpuBuffer buffer;
                    public GpuBufferSlice(GpuBuffer buffer) { this.buffer = buffer; }
                }""");
        s.put("com/mojang/renderpearl/api/buffers/GpuBuffer.java", """
                package com.mojang.renderpearl.api.buffers;
                public interface GpuBuffer extends com.mojang.renderpearl.util.UncheckedAutoCloseable {
                    default GpuBufferSlice slice() { return new GpuBufferSlice(this); }
                }""");
        s.put("com/mojang/renderpearl/api/commands/RenderPass.java", """
                package com.mojang.renderpearl.api.commands;
                import com.mojang.renderpearl.api.buffers.*;
                import com.mojang.renderpearl.api.pipeline.*;
                import java.util.Collection;
                import java.util.function.BiConsumer;
                public interface RenderPass extends com.mojang.renderpearl.util.UncheckedAutoCloseable {
                    RenderPassLayout.Subpass activeSubpass();
                    void setPipeline(CompiledRenderPipeline pipeline);
                    void setVertexBuffer(int slot, GpuBufferSlice slice);
                    void setIndexBuffer(GpuBuffer buffer, IndexType type);
                    <T> void drawMultipleIndexed(Collection<Draw<T>> draws, Collection<String> uniforms, T userData);
                    record RenderArea(int x, int y, int width, int height) {}
                    interface UniformUploader {}
                    record Draw<T>(int firstIndex, int indexCount, int baseVertex, BiConsumer<T, UniformUploader> uniformUploaderConsumer) {
                        public Draw(int firstIndex, int indexCount, int baseVertex) { this(firstIndex, indexCount, baseVertex, null); }
                    }
                }""");
        s.put("com/mojang/renderpearl/api/commands/CommandEncoder.java", """
                package com.mojang.renderpearl.api.commands;
                import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
                import com.mojang.renderpearl.api.textures.GpuTextureView;
                import java.util.*;
                import java.util.function.Supplier;
                public interface CommandEncoder {
                    RenderPass createRenderPass(Supplier<String> label, RenderPassLayout layout, GpuTextureView color, Optional<org.joml.Vector4fc> clear);
                    RenderPass createRenderPass(Supplier<String> label, RenderPassLayout layout, GpuTextureView color, Optional<org.joml.Vector4fc> clear,
                            GpuTextureView depth, OptionalDouble clearDepth);
                }""");
        s.put("com/mojang/renderpearl/api/commands/RenderPassDescriptor.java", """
                package com.mojang.renderpearl.api.commands;
                import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
                import com.mojang.renderpearl.api.textures.GpuTextureView;
                import java.util.*;
                import java.util.function.Supplier;
                public record RenderPassDescriptor(RenderPassLayout layout, List<String> attachments) {
                    public static Builder builder(Supplier<String> label, RenderPassLayout layout) { return new Builder(label, layout); }
                    public static class Builder {
                        final RenderPassLayout layout;
                        final List<String> attachments = new ArrayList<>();
                        public Builder(Supplier<String> label, RenderPassLayout layout) { this.layout = layout; }
                        public GpuTextureView withAttachment(GpuTextureView view) { attachments.add("load"); return view; }
                        public GpuTextureView withAttachment(GpuTextureView view, org.joml.Vector4fc clear) { attachments.add("color clear"); return view; }
                        public GpuTextureView withAttachment(GpuTextureView view, float clear) { attachments.add("depth " + clear); return view; }
                        public RenderPassDescriptor build() { return new RenderPassDescriptor(layout, attachments); }
                        public RenderPassDescriptor build(RenderPass.RenderArea area) { return build(); }
                    }
                }""");
        s.put("com/mojang/blaze3d/pipeline/RenderPipeline.java", """
                package com.mojang.blaze3d.pipeline;
                import com.mojang.renderpearl.api.pipeline.*;
                import java.util.*;
                public class RenderPipeline {
                    public final String location;
                    public final List<String> snippets;
                    public final boolean depthCleared;
                    public RenderPipeline(String location) { this(location, List.of(), false); }
                    RenderPipeline(String location, List<String> snippets, boolean depthCleared) {
                        this.location = location; this.snippets = snippets; this.depthCleared = depthCleared;
                    }
                    public net.minecraft.resources.Identifier getLocation() { return new net.minecraft.resources.Identifier(location); }
                    public static Builder builder(Snippet... snippets) { return new Builder(snippets); }
                    public static final class Snippet {
                        final String name;
                        // Like 26.4's ShaderDefines: a value is written as "#define NAME value", a flag as a bare "#define NAME".
                        public final Map<String, String> values;
                        public final Set<String> flags;
                        public Snippet(String name) { this(name, Map.of(), Set.of()); }
                        Snippet(String name, Map<String, String> values, Set<String> flags) {
                            this.name = name; this.values = new TreeMap<>(values); this.flags = new TreeSet<>(flags);
                        }
                    }
                    public static class Builder {
                        final List<String> snippets = new ArrayList<>();
                        final Map<String, String> values = new TreeMap<>();
                        final Set<String> flags = new TreeSet<>();
                        String location;
                        boolean depthCleared;
                        Builder(Snippet[] snippets) {
                            for (Snippet s : snippets) { this.snippets.add(s.name); values.putAll(s.values); flags.addAll(s.flags); }
                        }
                        public Builder withLocation(String location) { this.location = location; return this; }
                        public Builder withDepthStencilState(Optional<?> state) { depthCleared = state.isEmpty(); return this; }
                        public Builder withDepthStencilState(DepthStencilState state) { return this; }
                        public Builder withShaderDefine(String flag) { flags.add(flag); return this; }
                        public Builder withShaderDefine(String name, float value) { values.put(name, String.valueOf(value)); return this; }
                        public Builder withVertexShader(String shader) { return this; }
                        public Builder withFragmentShader(String shader) { return this; }
                        public Builder withBindGroupLayout(BindGroupLayout layout) { return this; }
                        public Builder withVertexBinding(int slot, com.mojang.blaze3d.vertex.VertexFormat format) { return this; }
                        public Builder withPrimitiveTopology(PrimitiveTopology topology) { return this; }
                        public Builder withColorTargetState(ColorTargetState state) { return this; }
                        public Builder withCull(boolean cull) { return this; }
                        public Snippet buildSnippet() { return new Snippet(String.join("+", snippets), values, flags); }
                        public RenderPipeline build() { return new RenderPipeline(location, snippets, depthCleared); }
                    }
                }""");
        s.put("com/mojang/blaze3d/systems/RenderSystem.java", """
                package com.mojang.blaze3d.systems;
                import com.mojang.blaze3d.pipeline.RenderPipeline;
                import com.mojang.renderpearl.api.pipeline.*;
                public final class RenderSystem {
                    public static CompiledRenderPipeline getCompiledPipeline(RenderPipeline pipeline, RenderPassLayout.Subpass subpass) {
                        return new test.Compiled(pipeline, subpass);
                    }
                    public static CompiledRenderPipeline getCompiledPipelineNullable(RenderPipeline pipeline, RenderPassLayout.Subpass subpass) {
                        return getCompiledPipeline(pipeline, subpass);
                    }
                    public static void queueFencedTask(Runnable task) { task.run(); }
                }""");
        s.put("com/mojang/renderpearl/util/ScissorState.java", """
                package com.mojang.renderpearl.util;
                public class ScissorState { public void enable(int x, int y, int w, int h) {} public void disable() {} }""");
        s.put("net/minecraft/client/renderer/RenderPassLayouts.java", """
                package net.minecraft.client.renderer;
                import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
                public class RenderPassLayouts {
                    public static final RenderPassLayout COLOR_ONLY = RenderPassLayout.simple("color", com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM);
                    public static final RenderPassLayout COLOR_DEPTH = RenderPassLayout.simple("color depth",
                            com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM, com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
                }""");
        s.put("net/minecraft/client/renderer/oit/OitStage.java", """
                package net.minecraft.client.renderer.oit;
                public enum OitStage { DEPTH_BOUNDS, TRANSMITTANCE, ACCUMULATE }""");
        s.put("net/minecraft/client/renderer/pipeline/RenderPipelines.java", """
                package net.minecraft.client.renderer.pipeline;
                import com.mojang.blaze3d.pipeline.RenderPipeline.Snippet;
                public class RenderPipelines {
                    public static final Snippet GLOBALS_SNIPPET = new Snippet("globals");
                    public static final Snippet OIT_DEPTH_BOUNDS_SNIPPET = new Snippet("oit_depth_bounds");
                    public static final Snippet OIT_TRANSMITTANCE_SNIPPET = new Snippet("oit_transmittance");
                    public static final Snippet OIT_ACCUMULATE_SNIPPET = new Snippet("oit_accumulate");
                }""");
        s.put("net/minecraft/client/renderer/rendertype/RenderSetup.java", """
                package net.minecraft.client.renderer.rendertype;
                import java.util.function.Function;
                public final class RenderSetup {
                    public static class RenderSetupBuilder {
                        private Function<Object, Object> pipelineProvider;
                        public RenderSetupBuilder(Function<Object, Object> provider) { pipelineProvider = provider; }
                    }
                }""");
        // 26.4's color target states are records, equal by blend and write mask alone.
        s.put("com/mojang/renderpearl/api/pipeline/ColorTargetState.java", """
                package com.mojang.renderpearl.api.pipeline;
                import java.util.Optional;
                public record ColorTargetState(Optional<BlendFunction> blendFunction, int writeMask) {
                    public ColorTargetState(BlendFunction blend) { this(Optional.of(blend), 15); }
                }""");
        s.put("com/mojang/renderpearl/api/pipeline/BlendFunction.java", """
                package com.mojang.renderpearl.api.pipeline;
                public class BlendFunction { public static final BlendFunction TRANSLUCENT = new BlendFunction(); }""");
        s.put("net/minecraft/resources/Identifier.java", """
                package net.minecraft.resources;
                public class Identifier {
                    private final String id;
                    public Identifier(String id) { this.id = id; }
                    public String toString() { return id; }
                }""");
        // A cache that refuses the subpasses and pipelines in "refused", as a failed compile answers null on 26.4.
        s.put("com/mojang/blaze3d/pipeline/PipelineCache.java", """
                package com.mojang.blaze3d.pipeline;
                import com.mojang.renderpearl.api.pipeline.*;
                import java.util.*;
                public class PipelineCache {
                    public final Set<Object> refused = new HashSet<>();
                    public CompiledRenderPipeline get(RenderPipeline pipeline, RenderPassLayout.Subpass subpass) {
                        return refused.contains(pipeline) || refused.contains(subpass) ? null : new test.Compiled(pipeline, subpass);
                    }
                }""");
        // The bindings, formats and states the rebuilt snippets compose; only their names matter here.
        s.put("com/mojang/renderpearl/api/pipeline/BindGroupLayout.java", "package com.mojang.renderpearl.api.pipeline; public class BindGroupLayout {}");
        s.put("net/minecraft/client/renderer/BindGroupLayouts.java", """
                package net.minecraft.client.renderer;
                import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
                public class BindGroupLayouts {
                    public static final BindGroupLayout DYNAMIC_TRANSFORMS = new BindGroupLayout(), PROJECTION = new BindGroupLayout(),
                            CHUNK_SECTION = new BindGroupLayout(), TERRAIN_INFO = new BindGroupLayout(), FOG = new BindGroupLayout(),
                            LIGHTING = new BindGroupLayout(), SAMPLER0 = new BindGroupLayout(), SAMPLER2 = new BindGroupLayout(),
                            SAMPLER0_SAMPLER2 = new BindGroupLayout();
                }""");
        s.put("com/mojang/blaze3d/vertex/VertexFormat.java", "package com.mojang.blaze3d.vertex; public class VertexFormat {}");
        s.put("com/mojang/blaze3d/vertex/DefaultVertexFormat.java", """
                package com.mojang.blaze3d.vertex;
                public class DefaultVertexFormat {
                    public static final VertexFormat BLOCK = new VertexFormat(), ENTITY = new VertexFormat(), PARTICLE = new VertexFormat(),
                            POSITION_COLOR = new VertexFormat(), POSITION_TEX_COLOR = new VertexFormat(),
                            POSITION_TEX_LIGHTMAP_COLOR = new VertexFormat(), POSITION_COLOR_NORMAL_LINE_WIDTH = new VertexFormat();
                }""");
        s.put("com/mojang/renderpearl/api/pipeline/PrimitiveTopology.java", """
                package com.mojang.renderpearl.api.pipeline;
                public enum PrimitiveTopology { LINES, TRIANGLES, QUADS }""");
        s.put("com/mojang/renderpearl/api/pipeline/CompareOp.java", """
                package com.mojang.renderpearl.api.pipeline;
                public enum CompareOp { GREATER_THAN_OR_EQUAL }""");
        s.put("com/mojang/renderpearl/api/pipeline/DepthStencilState.java", """
                package com.mojang.renderpearl.api.pipeline;
                public record DepthStencilState(CompareOp depthTest, boolean writeDepth) {
                    public static final DepthStencilState DEFAULT = new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true);
                }""");
        // Types the helpers' signatures name, which reflection loads; their members are not called here.
        s.put("com/mojang/blaze3d/platform/NativeImage.java", "package com.mojang.blaze3d.platform; public class NativeImage {}");
        s.put("com/mojang/renderpearl/api/pipeline/ShaderType.java", "package com.mojang.renderpearl.api.pipeline; public enum ShaderType { VERTEX }");
        s.put("net/minecraft/resources/FileToIdConverter.java", "package net.minecraft.resources; public class FileToIdConverter {}");
        s.put("com/mojang/blaze3d/pipeline/ShaderSource.java", "package com.mojang.blaze3d.pipeline; public interface ShaderSource {}");
        s.put("net/minecraft/client/renderer/rendertype/RenderType.java", "package net.minecraft.client.renderer.rendertype; public class RenderType {}");
        s.put("net/minecraft/client/particle/SingleQuadParticle.java", """
                package net.minecraft.client.particle;
                public class SingleQuadParticle { public static final class Layer {} }""");
        s.put("test/View.java", """
                package test;
                import com.mojang.renderpearl.api.GpuFormat;
                import com.mojang.renderpearl.api.textures.*;
                public class View implements GpuTextureView {
                    private final GpuTexture texture;
                    public View(GpuFormat format) { texture = new GpuTexture() {
                        public GpuFormat getFormat() { return format; }
                        public void close() {}
                    }; }
                    public GpuTexture texture() { return texture; }
                    public void close() {}
                }""");
        s.put("test/Color.java", "package test; public class Color implements org.joml.Vector4fc {}");
        s.put("test/Buffer.java", """
                package test;
                public class Buffer implements com.mojang.renderpearl.api.buffers.GpuBuffer {
                    final String name;
                    public Buffer(String name) { this.name = name; }
                    public String toString() { return name; }
                    public void close() {}
                }""");
        s.put("test/Compiled.java", """
                package test;
                public class Compiled implements com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline {
                    public final Object pipeline, subpass;
                    public Compiled(Object pipeline, Object subpass) { this.pipeline = pipeline; this.subpass = subpass; }
                    public boolean isClosed() { return false; }
                    public void close() {}
                }""");
        s.put("test/Pass.java", """
                package test;
                import com.mojang.renderpearl.api.buffers.*;
                import com.mojang.renderpearl.api.commands.RenderPass;
                import com.mojang.renderpearl.api.pipeline.*;
                import java.util.*;
                public class Pass implements RenderPass {
                    public final RenderPassLayout layout;
                    public CompiledRenderPipeline pipeline;
                    public final List<String> log = new ArrayList<>();
                    public Pass(RenderPassLayout layout) { this.layout = layout; }
                    public RenderPassLayout.Subpass activeSubpass() { return layout.subpass(0); }
                    public void setPipeline(CompiledRenderPipeline pipeline) { this.pipeline = pipeline; }
                    public void setVertexBuffer(int slot, GpuBufferSlice slice) { log.add("vertex " + slot + " " + slice.buffer); }
                    public void setIndexBuffer(GpuBuffer buffer, IndexType type) { log.add("index " + buffer + " " + type); }
                    public <T> void drawMultipleIndexed(Collection<Draw<T>> draws, Collection<String> uniforms, T userData) {
                        log.add("draw " + draws.size());
                        for (Draw<T> draw : draws) {
                            if (draw.uniformUploaderConsumer() != null) draw.uniformUploaderConsumer().accept(userData, null);
                        }
                    }
                    public void close() {}
                }""");
        s.put("test/Encoder.java", """
                package test;
                import com.mojang.renderpearl.api.commands.*;
                import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
                import com.mojang.renderpearl.api.textures.GpuTextureView;
                import java.util.*;
                import java.util.function.Supplier;
                public class Encoder implements CommandEncoder {
                    public RenderPassLayout lastLayout;
                    public RenderPass createRenderPass(Supplier<String> label, RenderPassLayout layout, GpuTextureView color,
                            Optional<org.joml.Vector4fc> clear) {
                        lastLayout = layout;
                        return new Pass(layout);
                    }
                    public RenderPass createRenderPass(Supplier<String> label, RenderPassLayout layout, GpuTextureView color,
                            Optional<org.joml.Vector4fc> clear, GpuTextureView depth, OptionalDouble clearDepth) {
                        return createRenderPass(label, layout, color, clear);
                    }
                }""");
        return s;
    }

    /** Compiles sources keyed by file path into classes keyed by internal name. */
    private static Map<String, byte[]> compile(Path dir, Map<String, String> sources) throws Exception {
        Path src = dir.resolve("src");
        Path out = dir.resolve("out");
        List<String> args = new ArrayList<>(List.of("-d", out.toString(), "--release", "17", "-nowarn"));
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = src.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            args.add(file.toString());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "the tests need a JDK to compile the stand-ins");
        assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])), "the stand-ins must compile");
        Map<String, byte[]> classes = new HashMap<>();
        try (var files = Files.walk(out)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".class"))::iterator) {
                String name = out.relativize(file).toString().replace(java.io.File.separatorChar, '/');
                classes.put(name.substring(0, name.length() - ".class".length()), Files.readAllBytes(file));
            }
        }
        return classes;
    }

    /** A loader that defines its own classes first; the game's holds the stand-ins, the mod copy the helpers. */
    private static final class Loader extends ClassLoader {
        private final Map<String, byte[]> classes = new HashMap<>();

        Loader(ClassLoader parent, Map<String, byte[]> classes) {
            super(parent);
            classes.forEach((name, bytes) -> this.classes.put(name.replace('/', '.'), bytes));
        }

        @Override
        protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            Class<?> loaded = findLoadedClass(name);
            if (loaded != null) return loaded;
            byte[] bytes = classes.get(name);
            return bytes == null ? super.loadClass(name, resolve) : defineClass(name, bytes, 0, bytes.length);
        }

        Class<?> type(String owner) throws ClassNotFoundException {
            return loadClass(owner.replace('/', '.'));
        }

        /** Calls the public static method of {@code owner} named {@code name} with {@code args.length} arguments. */
        Object call(String owner, String name, Object... args) throws Throwable {
            return invoke(type(owner), null, name, args);
        }

        /** Calls the public instance method named {@code name} on {@code target}. */
        Object call(Object target, String name, Object... args) throws Throwable {
            return invoke(target.getClass(), target, name, args);
        }

        private static Object invoke(Class<?> type, Object target, String name, Object[] args) throws Throwable {
            for (Method method : type.getMethods()) {
                if (!method.getName().equals(name) || method.getParameterCount() != args.length || !accepts(method, args)) continue;
                try {
                    method.setAccessible(true);
                    return method.invoke(target, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }
            throw new AssertionError("no method " + type.getName() + "." + name + " takes these " + args.length + " arguments");
        }

        private static boolean accepts(Method method, Object[] args) {
            Class<?>[] types = method.getParameterTypes();
            for (int i = 0; i < args.length; i++) {
                Class<?> boxed = types[i] == int.class ? Integer.class : types[i];
                if (args[i] != null && !boxed.isInstance(args[i])) return false;
            }
            return true;
        }

        Object constant(String owner, String name) throws Exception {
            return type(owner).getField(name).get(null);
        }

        Object newInstance(String owner, Object... args) throws Exception {
            for (var constructor : type(owner).getDeclaredConstructors()) {
                if (constructor.getParameterCount() != args.length) continue;
                constructor.setAccessible(true);
                return constructor.newInstance(args);
            }
            throw new AssertionError("no constructor of " + owner + " takes " + args.length + " arguments");
        }

        /** A public field, or the record accessor of that name. */
        Object read(Object target, String name) throws Exception {
            try {
                return target.getClass().getField(name).get(target);
            } catch (NoSuchFieldException recordComponent) {
                Method accessor = target.getClass().getMethod(name);
                accessor.setAccessible(true);
                return accessor.invoke(target);
            }
        }
    }
}
