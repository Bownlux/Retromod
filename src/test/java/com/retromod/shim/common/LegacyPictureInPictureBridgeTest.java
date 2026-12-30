/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.retromod.shim.common.BridgeHarness.*;
import static org.junit.jupiter.api.Assertions.*;

/** #451: Item Interactions draws the carried item through its own 26.1 picture-in-picture renderer on 26.2 and newer. */
class LegacyPictureInPictureBridgeTest {

    private static final String RENDERER = "mod/FloatingItemRenderer";
    private static final String BROKEN = "mod/BrokenRenderer";
    private static final String VANILLA = "mod/VanillaStyleRenderer";
    private static final String CLOSING = "mod/ClosingRenderer";
    private static final String REGISTRATION = "mod/PipRegistration";

    @TempDir
    static Path dir;

    /** A 26.1 renderer that submits into its own storage and renders it through its own dispatcher. */
    private static Map<String, byte[]> mod;
    /** 26.2's renderer: built without a buffer source, it hands its draw a storage and renders that itself. */
    private static Map<String, byte[]> host262;
    /** A NeoForge 26.1 mod registering its renderer with a factory that takes the buffer source. */
    private static Map<String, byte[]> neoMod;

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @BeforeAll
    static void compileShapes() throws Exception {
        Map<String, String> common = new HashMap<>(Map.of(
                "com/mojang/blaze3d/vertex/PoseStack.java", """
                        package com.mojang.blaze3d.vertex;
                        public class PoseStack { public void pushPose() {} }""",
                "net/minecraft/client/renderer/state/gui/pip/PictureInPictureRenderState.java", """
                        package net.minecraft.client.renderer.state.gui.pip;
                        public interface PictureInPictureRenderState {}""",
                "net/minecraft/client/renderer/state/gui/GuiRenderState.java", """
                        package net.minecraft.client.renderer.state.gui;
                        public class GuiRenderState {}""",
                "net/minecraft/client/renderer/SubmitNodeCollector.java", """
                        package net.minecraft.client.renderer;
                        public interface SubmitNodeCollector { void submitItem(String item); }""",
                "net/minecraft/client/renderer/SubmitNodeStorage.java", """
                        package net.minecraft.client.renderer;
                        public class SubmitNodeStorage implements SubmitNodeCollector {
                            public final java.util.List<String> items = new java.util.ArrayList<>();
                            public void submitItem(String item) { items.add(item); }
                        }"""));
        Map<String, String> old = new HashMap<>(common);
        old.putAll(Map.of(
                "net/minecraft/client/renderer/MultiBufferSource.java", """
                        package net.minecraft.client.renderer;
                        public interface MultiBufferSource { class BufferSource implements MultiBufferSource {} }""",
                "net/minecraft/client/renderer/OutlineBufferSource.java", """
                        package net.minecraft.client.renderer;
                        public class OutlineBufferSource {}""",
                "net/minecraft/client/renderer/RenderBuffers.java", """
                        package net.minecraft.client.renderer;
                        public class RenderBuffers { public OutlineBufferSource outlineBufferSource() { return null; } }""",
                "net/minecraft/client/renderer/feature/FeatureRenderDispatcher.java", """
                        package net.minecraft.client.renderer.feature;
                        import net.minecraft.client.renderer.*;
                        public class FeatureRenderDispatcher implements AutoCloseable {
                            private final SubmitNodeStorage storage;
                            public FeatureRenderDispatcher(SubmitNodeStorage storage,
                                    net.minecraft.client.resources.model.ModelManager models, MultiBufferSource.BufferSource buffers,
                                    net.minecraft.client.resources.model.sprite.AtlasManager atlases, OutlineBufferSource outlines,
                                    MultiBufferSource.BufferSource crumbling, net.minecraft.client.gui.Font font,
                                    net.minecraft.client.renderer.state.GameRenderState state) { this.storage = storage; }
                            public SubmitNodeStorage getSubmitNodeStorage() { return storage; }
                            public void renderAllFeatures() {}
                            public void close() {}
                        }""",
                "net/minecraft/client/resources/model/ModelManager.java", "package net.minecraft.client.resources.model; public class ModelManager {}",
                "net/minecraft/client/resources/model/sprite/AtlasManager.java", "package net.minecraft.client.resources.model.sprite; public class AtlasManager {}",
                "net/minecraft/client/gui/Font.java", "package net.minecraft.client.gui; public class Font {}",
                "net/minecraft/client/renderer/state/GameRenderState.java", "package net.minecraft.client.renderer.state; public class GameRenderState {}",
                "net/minecraft/client/renderer/GameRenderer.java", """
                        package net.minecraft.client.renderer;
                        import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
                        public class GameRenderer {
                            private final FeatureRenderDispatcher dispatcher = new FeatureRenderDispatcher(new SubmitNodeStorage(),
                                    null, null, null, null, null, null, null);
                            public FeatureRenderDispatcher getFeatureRenderDispatcher() { return dispatcher; }
                        }"""));
        old.put("net/minecraft/client/gui/render/pip/PictureInPictureRenderer.java", """
                package net.minecraft.client.gui.render.pip;
                import com.mojang.blaze3d.vertex.PoseStack;
                import net.minecraft.client.renderer.*;
                import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
                public abstract class PictureInPictureRenderer<T extends PictureInPictureRenderState> {
                    protected final MultiBufferSource.BufferSource bufferSource;
                    public final SubmitNodeStorage drawn = new SubmitNodeStorage();
                    public Object preparedWith;
                    protected PictureInPictureRenderer(MultiBufferSource.BufferSource bufferSource) { this.bufferSource = bufferSource; }
                    public void prepare(T state) { renderToTexture(state, new PoseStack()); }
                    public void prepare(T state, net.minecraft.client.renderer.state.gui.GuiRenderState gui, int scale) { prepare(state); }
                    public abstract Class<T> getRenderStateClass();
                    protected abstract void renderToTexture(T state, PoseStack poseStack);
                }""");
        old.put("mod/ItemState.java", """
                package mod;
                public record ItemState(String item) implements net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState {}""");
        old.put("mod/FloatingItemRenderer.java", """
                package mod;
                import com.mojang.blaze3d.vertex.PoseStack;
                import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
                import net.minecraft.client.renderer.*;
                import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
                public class FloatingItemRenderer extends PictureInPictureRenderer<ItemState> {
                    public FloatingItemRenderer(MultiBufferSource.BufferSource bufferSource) { super(bufferSource); }
                    public Class<ItemState> getRenderStateClass() { return ItemState.class; }
                    protected void renderToTexture(ItemState state, PoseStack poseStack) {
                        SubmitNodeStorage storage = new SubmitNodeStorage();
                        storage.submitItem(state.item());
                        FeatureRenderDispatcher dispatcher = new FeatureRenderDispatcher(storage, null, bufferSource, null,
                                new RenderBuffers().outlineBufferSource(), null, null, null);
                        dispatcher.renderAllFeatures();
                    }
                    /** The dispatcher 26.1's three-argument prepare drew with. */
                    public static Object preparedWith(String item) {
                        FloatingItemRenderer renderer = new FloatingItemRenderer(null);
                        renderer.prepare(new ItemState(item), new net.minecraft.client.renderer.state.gui.GuiRenderState(), 2);
                        return renderer.preparedWith;
                    }
                    /** What the host drew for one carried item. */
                    public static java.util.List<String> draw(String item) {
                        FloatingItemRenderer renderer = new FloatingItemRenderer(null);
                        renderer.prepare(new ItemState(item));
                        return renderer.drawn.items;
                    }
                }""");
        old.put("mod/BrokenRenderer.java", """
                package mod;
                import com.mojang.blaze3d.vertex.PoseStack;
                import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
                import net.minecraft.client.renderer.MultiBufferSource;
                public class BrokenRenderer extends PictureInPictureRenderer<ItemState> {
                    public BrokenRenderer(MultiBufferSource.BufferSource bufferSource) { super(bufferSource); }
                    public Class<ItemState> getRenderStateClass() { return ItemState.class; }
                    protected void renderToTexture(ItemState state, PoseStack poseStack) { poseStack.pushPose(); }
                    /** How many items the host drew over two frames whose draw reaches a removed member. */
                    public static int drawTwice() {
                        BrokenRenderer renderer = new BrokenRenderer(null);
                        renderer.prepare(new ItemState("stone"));
                        renderer.prepare(new ItemState("stone"));
                        return renderer.drawn.items.size();
                    }
                }""");
        old.put("mod/VanillaStyleRenderer.java", """
                package mod;
                import com.mojang.blaze3d.vertex.PoseStack;
                import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
                import net.minecraft.client.renderer.*;
                import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
                public class VanillaStyleRenderer extends PictureInPictureRenderer<ItemState> {
                    static final GameRenderer GAME = new GameRenderer();
                    public VanillaStyleRenderer(MultiBufferSource.BufferSource bufferSource) { super(bufferSource); }
                    public Class<ItemState> getRenderStateClass() { return ItemState.class; }
                    protected void renderToTexture(ItemState state, PoseStack poseStack) {
                        FeatureRenderDispatcher dispatcher = GAME.getFeatureRenderDispatcher();
                        dispatcher.getSubmitNodeStorage().submitItem(state.item());
                        dispatcher.renderAllFeatures();
                    }
                    public static java.util.List<String> draw(String item) {
                        VanillaStyleRenderer renderer = new VanillaStyleRenderer(null);
                        renderer.prepare(new ItemState(item));
                        return renderer.drawn.items;
                    }
                }""");
        old.put("mod/ClosingRenderer.java", """
                package mod;
                import com.mojang.blaze3d.vertex.PoseStack;
                import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
                import net.minecraft.client.renderer.*;
                import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
                public class ClosingRenderer extends PictureInPictureRenderer<ItemState> {
                    public ClosingRenderer(MultiBufferSource.BufferSource bufferSource) { super(bufferSource); }
                    public Class<ItemState> getRenderStateClass() { return ItemState.class; }
                    protected void renderToTexture(ItemState state, PoseStack poseStack) {
                        SubmitNodeStorage storage = new SubmitNodeStorage();
                        try (FeatureRenderDispatcher dispatcher = new FeatureRenderDispatcher(storage, null, bufferSource, null,
                                null, null, null, null)) {
                            storage.submitItem(state.item());
                            dispatcher.renderAllFeatures();
                        }
                    }
                    /** What the host drew over two frames. */
                    public static java.util.List<String> drawTwice(String item) {
                        ClosingRenderer renderer = new ClosingRenderer(null);
                        renderer.prepare(new ItemState(item));
                        renderer.prepare(new ItemState(item));
                        return renderer.drawn.items;
                    }
                }""");
        mod = only(compile(dir.resolve("old"), old), "mod/");

        Map<String, String> host = new HashMap<>(common);
        host.put("com/mojang/blaze3d/vertex/PoseStack.java", """
                package com.mojang.blaze3d.vertex;
                public class PoseStack {}""");
        host.put("net/minecraft/client/renderer/RenderBuffers.java", """
                package net.minecraft.client.renderer;
                public class RenderBuffers {}""");
        host.put("net/minecraft/client/renderer/feature/FeatureRenderDispatcher.java", """
                package net.minecraft.client.renderer.feature;
                public class FeatureRenderDispatcher implements AutoCloseable { public void close() {} }""");
        host.put("net/minecraft/client/renderer/GameRenderer.java", """
                package net.minecraft.client.renderer;
                import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
                public class GameRenderer {
                    private final FeatureRenderDispatcher dispatcher = new FeatureRenderDispatcher();
                    public FeatureRenderDispatcher featureRenderDispatcher() { return dispatcher; }
                }""");
        host.put("net/minecraft/client/gui/render/pip/PictureInPictureRenderer.java", """
                package net.minecraft.client.gui.render.pip;
                import com.mojang.blaze3d.vertex.PoseStack;
                import net.minecraft.client.renderer.*;
                import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
                public abstract class PictureInPictureRenderer<T extends PictureInPictureRenderState> {
                    public final SubmitNodeStorage drawn = new SubmitNodeStorage();
                    public Object preparedWith;
                    public PictureInPictureRenderer() {}
                    public void prepare(T state) { renderToTexture(state, new PoseStack(), drawn); }
                    public void prepare(T state, net.minecraft.client.renderer.state.gui.GuiRenderState gui,
                            net.minecraft.client.renderer.feature.FeatureRenderDispatcher dispatcher, int scale) {
                        preparedWith = dispatcher;
                        prepare(state);
                    }
                    public abstract Class<T> getRenderStateClass();
                    protected abstract void renderToTexture(T state, PoseStack poseStack, SubmitNodeCollector collector);
                }""");
        host.put("net/minecraft/client/Minecraft.java", """
                package net.minecraft.client;
                public class Minecraft {
                    private static final Minecraft INSTANCE = new Minecraft();
                    public final net.minecraft.client.renderer.GameRenderer gameRenderer = new net.minecraft.client.renderer.GameRenderer();
                    public static Minecraft getInstance() { return INSTANCE; }
                }""");
        host262 = compile(dir.resolve("host"), host);

        neoMod = only(compile(dir.resolve("neo"), Map.of(
                "net/neoforged/neoforge/client/event/RegisterPictureInPictureRenderersEvent.java", """
                        package net.neoforged.neoforge.client.event;
                        public class RegisterPictureInPictureRenderersEvent {
                            public void register(Class<?> type, java.util.function.Function<Object, Object> factory) {}
                        }""",
                "mod/PipRegistration.java", """
                        package mod;
                        import net.neoforged.neoforge.client.event.RegisterPictureInPictureRenderersEvent;
                        public class PipRegistration {
                            public static void register(RegisterPictureInPictureRenderersEvent event) {
                                event.register(String.class, buffers -> "renderer");
                            }
                        }""")), "mod/");
    }

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("on 26.2 the old renderer fails as written, and once bridged the host draws what its old draw submitted")
    void oldDrawSubmitsIntoTheHostsStorage() throws Throwable {
        Run old = new Run(host262, mod);
        assertInstanceOf(NoSuchMethodError.class, assertThrows(Throwable.class, () -> old.call(RENDERER, "draw", "stone")),
                "26.2's renderer has no buffer-source constructor");

        Run bridged = new Run(host262, transform("26.2", LegacyPictureInPictureBridgeTest::registerBuffers, mod));
        assertEquals(List.of("stone"), bridged.call(RENDERER, "draw", "stone"),
                "the item lands in the storage the host renders, once, with no dispatcher of its own");
    }

    @Test
    @DisplayName("26.1's three-argument prepare draws with the game renderer's dispatcher, which the host's own GUI pass hands in")
    void oldPrepareUsesTheGameDispatcher() throws Throwable {
        Run bridged = new Run(host262, transform("26.2", LegacyPictureInPictureBridgeTest::registerBuffers, mod));
        Object minecraft = bridged.loadClass("net.minecraft.client.Minecraft").getMethod("getInstance").invoke(null);
        Object gameRenderer = minecraft.getClass().getField("gameRenderer").get(minecraft);
        Object dispatcher = gameRenderer.getClass().getMethod("featureRenderDispatcher").invoke(gameRenderer);

        assertSame(dispatcher, bridged.call(RENDERER, "preparedWith", "stone"));
    }

    @Test
    @DisplayName("a draw that takes the game's dispatcher, as vanilla's renderers did up to 26.1, submits into the host's storage")
    void vanillaStyleDrawFindsTheRenamedDispatcher() throws Throwable {
        Run bridged = new Run(host262, transform("26.2", LegacyPictureInPictureBridgeTest::registerBuffers, mod));
        assertEquals(List.of("stone"), bridged.call(VANILLA, "draw", "stone"),
                "getFeatureRenderDispatcher() is featureRenderDispatcher() on 26.2, and its old storage is the host's");
    }

    @Test
    @DisplayName("a try-with-resources around the old dispatcher closes its stand-in without failing")
    void closedOldDispatcherKeepsDrawing() throws Throwable {
        Run bridged = new Run(host262, transform("26.2", LegacyPictureInPictureBridgeTest::registerBuffers, mod));
        assertEquals(List.of("stone", "stone"), bridged.call(CLOSING, "drawTwice", "stone"), "both frames draw");
    }

    @Test
    @DisplayName("an old draw that reaches a removed member stays empty instead of failing every frame")
    void brokenDrawStaysEmpty() throws Throwable {
        Run bridged = new Run(host262, transform("26.2", LegacyPictureInPictureBridgeTest::registerBuffers, mod));
        assertEquals(0, bridged.call(BROKEN, "drawTwice"), "PoseStack.pushPose is gone from this host");
    }

    @Test
    @DisplayName("the renderer moves onto the rebuilt base, and a host before 26.2 keeps it as written")
    void gatedOnTheHost() {
        ClassNode renderer = read(transform("26.3", LegacyPictureInPictureBridge::register, mod).get(RENDERER));
        assertEquals(LegacyPictureInPictureBridge.BASE, renderer.superName);
        ClassNode kept = read(transform("26.1", LegacyPictureInPictureBridge::register, mod).get(RENDERER));
        assertEquals(LegacyPictureInPictureBridge.RENDERER, kept.superName);

        ClassNode host = new ClassNode();
        host.methods.add(new MethodNode(Opcodes.ACC_PROTECTED | Opcodes.ACC_ABSTRACT, "renderToTexture",
                "(Lnet/minecraft/client/renderer/state/gui/pip/PictureInPictureRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;)V",
                null, null));
        assertFalse(LegacyPictureInPictureBridge.drawsIntoCollector(host), "26.1.2's draw takes no collector");
        host.methods.get(0).desc = LegacyPictureInPictureBridge.NEW_DRAW;
        assertTrue(LegacyPictureInPictureBridge.drawsIntoCollector(host), "26.2's does");

        ClassNode game = new ClassNode();
        game.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "getFeatureRenderDispatcher",
                LegacyPictureInPictureBridge.DISPATCHER_GETTER, null, null));
        assertFalse(LegacyPictureInPictureBridge.renamedDispatcherGetter(game), "26.1.2 has the old getter");
        game.methods.get(0).name = "featureRenderDispatcher";
        assertTrue(LegacyPictureInPictureBridge.renamedDispatcherGetter(game), "26.2 renamed it");
    }

    @Test
    @DisplayName("a NeoForge 26.1 registration goes through the helper that wraps its factory as a supplier")
    void neoForgeRegistrationTakesASupplier() {
        Map<String, byte[]> out = transform("26.2", LegacyPictureInPictureBridge::registerNeoForge, neoMod);
        assertTrue(calls(out.get(REGISTRATION), "register").contains(LegacyPictureInPictureBridge.NEOFORGE_HELPER
                        + ".register(L" + LegacyPictureInPictureBridge.NEOFORGE_EVENT + ";"
                        + LegacyPictureInPictureBridge.OLD_REGISTER.substring(1)),
                "the old register(type, factory) has no NeoForge 26.2 counterpart");

        ClassNode event = new ClassNode();
        event.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "register", LegacyPictureInPictureBridge.OLD_REGISTER, null, null));
        assertFalse(LegacyPictureInPictureBridge.registersSuppliers(event), "NeoForge 26.1.2 takes the factory");
        event.methods.get(0).desc = LegacyPictureInPictureBridge.NEW_REGISTER;
        assertTrue(LegacyPictureInPictureBridge.registersSuppliers(event), "NeoForge 26.2 takes a supplier");
    }

    @Test
    @DisplayName("a renderer registered from the game renderer's constructor gets no buffers rather than a crash")
    void renderBuffersDuringGameRendererConstruction() throws Throwable {
        Map<String, byte[]> host = compile(dir.resolve("client"), Map.of(
                "net/minecraft/client/renderer/RenderBuffers.java", "package net.minecraft.client.renderer; public class RenderBuffers {}",
                "net/minecraft/client/renderer/GameRenderer.java", """
                        package net.minecraft.client.renderer;
                        public class GameRenderer {
                            private final RenderBuffers buffers = new RenderBuffers();
                            public RenderBuffers renderBuffers() { return buffers; }
                        }""",
                "net/minecraft/client/Minecraft.java", """
                        package net.minecraft.client;
                        public class Minecraft { public net.minecraft.client.renderer.GameRenderer gameRenderer; }"""));
        RetromodTransformer.getInstance().clearRedirectsForTesting();
        RenderBufferSynthetics.register(RetromodTransformer.getInstance());
        LegacyRenderBuffersBridge.register(RetromodTransformer.getInstance());
        Run run = new Run(host, Map.of());
        Object minecraft = run.loadClass("net.minecraft.client.Minecraft").getDeclaredConstructor().newInstance();

        assertNull(run.call(LegacyRenderBuffersBridge.INTERNAL, "renderBuffers", minecraft),
                "Item Interactions' mixin builds its renderer before Minecraft holds the game renderer");
        Object renderer = run.loadClass("net.minecraft.client.renderer.GameRenderer").getDeclaredConstructor().newInstance();
        minecraft.getClass().getField("gameRenderer").set(minecraft, renderer);
        assertNotNull(run.call(LegacyRenderBuffersBridge.INTERNAL, "renderBuffers", minecraft), "later it has them");
    }

    /** The buffer-source stand-ins the old renderer names, then this bridge. */
    private static void registerBuffers(RetromodTransformer t) {
        RenderBufferSynthetics.register(t);
        LegacyPictureInPictureBridge.registerRedirects(t);
        LegacyPictureInPictureBridge.registerDispatcherGetter(t);
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }
}
