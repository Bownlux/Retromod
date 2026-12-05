/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/** Keeps a 26.1 picture-in-picture renderer drawing where 26.2 made it submit into the host's collector. */
public final class LegacyPictureInPictureBridge {

    static final String RENDERER = "net/minecraft/client/gui/render/pip/PictureInPictureRenderer";
    static final String BASE = RebuiltApiClasses.ROOT + "minecraft/client/gui/render/pip/LegacyPictureInPictureRenderer";
    static final String STORAGE = "net/minecraft/client/renderer/SubmitNodeStorage";
    static final String DISPATCHER = "net/minecraft/client/renderer/feature/FeatureRenderDispatcher";
    static final String RENDER_BUFFERS = "net/minecraft/client/renderer/RenderBuffers";
    static final String GAME_RENDERER = "net/minecraft/client/renderer/GameRenderer";
    static final String OUTLINE = "net/minecraft/client/renderer/OutlineBufferSource";
    static final String OUTLINE_HELPER = "com/retromod/generated/LegacyOutlineBufferSource";
    static final String NEOFORGE_EVENT = "net/neoforged/neoforge/client/event/RegisterPictureInPictureRenderersEvent";
    static final String NEOFORGE_HELPER = RebuiltApiClasses.ROOT + "neoforge/client/event/LegacyPictureInPictureRenderers";
    static final String OLD_REGISTER = "(Ljava/lang/Class;Ljava/util/function/Function;)V";
    static final String NEW_REGISTER = "(Ljava/lang/Class;Ljava/util/function/Supplier;)V";
    static final String NEW_DRAW = "(Lnet/minecraft/client/renderer/state/gui/pip/PictureInPictureRenderState;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V";
    private static final String BUFFER_SOURCE = "Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;";
    /** 26.1's dispatcher over a storage of the caller's own, which 26.2 removed with its buffer sources. */
    static final String OLD_DISPATCHER = "(L" + STORAGE + ";Lnet/minecraft/client/resources/model/ModelManager;"
            + BUFFER_SOURCE + "Lnet/minecraft/client/resources/model/sprite/AtlasManager;L" + OUTLINE + ";"
            + BUFFER_SOURCE + "Lnet/minecraft/client/gui/Font;Lnet/minecraft/client/renderer/state/GameRenderState;)V";
    /** The same dispatcher as 1.21.9 to 1.21.11 built it, with the block renderer and no game render state. */
    static final String OLD_DISPATCHER_1219 = "(L" + STORAGE + ";Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;"
            + BUFFER_SOURCE + "Lnet/minecraft/client/resources/model/sprite/AtlasManager;L" + OUTLINE + ";"
            + BUFFER_SOURCE + "Lnet/minecraft/client/gui/Font;)V";
    static final String DISPATCHER_GETTER = "()L" + DISPATCHER + ";";

    private LegacyPictureInPictureBridge() {}

    /** Registers from the 26.1 to 26.2 moves, when the host's renderer draws into a collector it hands in. */
    public static void register(RetromodTransformer t) {
        if (drawsIntoCollector(ClassResourceInspector.read(RENDERER))) registerRedirects(t);
        if (renamedDispatcherGetter(ClassResourceInspector.read(GAME_RENDERER))) registerDispatcherGetter(t);
    }

    /** {@code GameRenderer.getFeatureRenderDispatcher()}, which 26.2 renamed {@code featureRenderDispatcher()}. */
    static void registerDispatcherGetter(RetromodTransformer t) {
        // Vanilla's own renderers reached the game's dispatcher this way up to 26.1, and mods copied them.
        t.registerMethodRedirect(GAME_RENDERER, "getFeatureRenderDispatcher", DISPATCHER_GETTER,
                GAME_RENDERER, "featureRenderDispatcher", DISPATCHER_GETTER);
    }

    /** Unconditional registration for transform-shape tests. */
    static void registerRedirects(RetromodTransformer t) {
        RebuiltApiClasses.registerTree(t, BASE);
        // An old renderer keeps its constructor, its buffer source and its two-argument draw on the rebuilt
        // base, which answers the host's new draw from them. A mixin into a renderer keeps its declared base.
        t.registerSuperclassRebaseSkippingMixins(RENDERER, BASE);
        // The old draw made its own storage and rendered it through its own dispatcher. Inside it, the
        // storage is the host's, which the host renders once the draw returns, so the dispatcher does nothing.
        t.registerConstructorRedirect(STORAGE, "()V", BASE, "submitNodeStorage", "()L" + STORAGE + ";");
        t.registerConstructorRedirect(DISPATCHER, OLD_DISPATCHER, BASE, "featureRenderDispatcher",
                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;"
                        + "Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)L" + DISPATCHER + ";");
        t.registerConstructorRedirect(DISPATCHER, OLD_DISPATCHER_1219, BASE, "featureRenderDispatcher",
                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;"
                        + "Ljava/lang/Object;Ljava/lang/Object;)L" + DISPATCHER + ";");
        t.registerMethodRedirect(DISPATCHER, "renderAllFeatures", "()V", BASE, "renderAllFeatures", "(L" + DISPATCHER + ";)V");
        // That dispatcher stand-in is null, and a try-with-resources around a new one closes it without a null check.
        t.registerMethodRedirect(DISPATCHER, "close", "()V", BASE, "close", "(L" + DISPATCHER + ";)V");
        // Vanilla's own renderers took the storage from the game's dispatcher, which mods copied.
        t.registerMethodRedirect(DISPATCHER, "getSubmitNodeStorage", "()L" + STORAGE + ";",
                BASE, "submitNodeStorage", "(L" + DISPATCHER + ";)L" + STORAGE + ";");
        // 26.2 removed the outline buffers, which an old draw only handed to its dispatcher. The helper answers null
        // under the old type, so no cast names the missing class; a mod that draws with them still fails there.
        t.registerSyntheticClass(OUTLINE_HELPER, outlineHelper());
        t.registerMethodRedirect(RENDER_BUFFERS, "outlineBufferSource", "()L" + OUTLINE + ";",
                OUTLINE_HELPER, "outlineBufferSource", "(L" + RENDER_BUFFERS + ";)L" + OUTLINE + ";");
    }

    /** {@code outlineBufferSource(buffers)}, which answers null. */
    static byte[] outlineHelper() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, OUTLINE_HELPER, null,
                "java/lang/Object", null);
        MethodVisitor outline = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "outlineBufferSource",
                "(L" + RENDER_BUFFERS + ";)L" + OUTLINE + ";", null, null);
        outline.visitCode();
        outline.visitInsn(Opcodes.ACONST_NULL);
        outline.visitInsn(Opcodes.ARETURN);
        outline.visitMaxs(0, 0);
        outline.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    /** Registers from NeoForge's 26.1 to 26.2 shim, when the host's registration event takes a supplier. */
    public static void registerNeoForge(RetromodTransformer t) {
        if (registersSuppliers(ClassResourceInspector.read(NEOFORGE_EVENT))) registerNeoForgeRedirect(t);
    }

    /** Unconditional registration for transform-shape tests. */
    static void registerNeoForgeRedirect(RetromodTransformer t) {
        // NeoForge 26.2 builds each renderer from a supplier; the old factory took the buffer source 26.2 removed.
        RebuiltApiClasses.registerTree(t, NEOFORGE_HELPER);
        t.registerMethodRedirect(NEOFORGE_EVENT, "register", OLD_REGISTER,
                NEOFORGE_HELPER, "register", "(L" + NEOFORGE_EVENT + ";" + OLD_REGISTER.substring(1));
    }

    /** Whether the host's event registers suppliers and not old factories; offline, a 26.2 or newer target. */
    static boolean registersSuppliers(ClassNode event) {
        if (event == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.2") >= 0;
        boolean suppliers = false;
        for (MethodNode method : event.methods) {
            if (!method.name.equals("register")) continue;
            if (method.desc.equals(OLD_REGISTER)) return false;
            if (method.desc.equals(NEW_REGISTER)) suppliers = true;
        }
        return suppliers;
    }

    /** Whether the host's game renderer has 26.2's {@code featureRenderDispatcher()} only; offline, a 26.2 or newer target. */
    static boolean renamedDispatcherGetter(ClassNode gameRenderer) {
        if (gameRenderer == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.2") >= 0;
        boolean renamed = false;
        for (MethodNode method : gameRenderer.methods) {
            if (!method.desc.equals(DISPATCHER_GETTER)) continue;
            if (method.name.equals("getFeatureRenderDispatcher")) return false;
            if (method.name.equals("featureRenderDispatcher")) renamed = true;
        }
        return renamed;
    }

    /** Whether the host's renderer has 26.2's draw into a collector; offline, a 26.2 or newer target. */
    static boolean drawsIntoCollector(ClassNode renderer) {
        if (renderer == null) return RetromodVersion.compareMcVersions(RetromodVersion.TARGET_MC_VERSION, "26.2") >= 0;
        for (MethodNode method : renderer.methods) {
            if (method.name.equals("renderToTexture") && method.desc.equals(NEW_DRAW)) return true;
        }
        return false;
    }
}
