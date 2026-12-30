/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.render.pip;

import com.mojang.blaze3d.vertex.PoseStack;
import com.retromod.shim.common.embedded.LegacyLog;
import com.retromod.shim.common.embedded.MultiBufferSourceImpl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;

/** The picture-in-picture renderer mods extended before 26.2 made it draw into the host's submit collector. */
public abstract class LegacyPictureInPictureRenderer<T extends PictureInPictureRenderState> extends PictureInPictureRenderer<T> {

    // The collector of the draw running on this thread, which an old draw's own storage stands for.
    private static final ThreadLocal<SubmitNodeCollector> DRAWING = new ThreadLocal<>();

    protected final MultiBufferSourceImpl bufferSource;
    private boolean failed;

    protected LegacyPictureInPictureRenderer(MultiBufferSourceImpl bufferSource) {
        this.bufferSource = bufferSource;
    }

    /** 26.1's {@code prepare(state, gui, scale)}, with the game renderer's dispatcher, which the game's own GUI pass hands in too. */
    public void prepare(T state, GuiRenderState gui, int scale) {
        prepare(state, gui, Minecraft.getInstance().gameRenderer.featureRenderDispatcher(), scale);
    }

    /** The old draw, which submitted into a storage it made and then rendered that storage itself. */
    protected abstract void renderToTexture(T state, PoseStack poseStack);

    @Override
    protected void renderToTexture(T state, PoseStack poseStack, SubmitNodeCollector collector) {
        if (failed) return;
        SubmitNodeCollector outer = DRAWING.get();
        DRAWING.set(collector);
        try {
            renderToTexture(state, poseStack);
        } catch (LinkageError | RuntimeException missing) {
            // The old draw reached a member this host lacks or a stand-in it cannot use; it stays empty, as it was
            // before this bridge, instead of failing every frame.
            failed = true;
            LegacyLog.warn("Retromod stopped the old picture-in-picture renderer " + getClass().getName()
                    + " because it uses something this Minecraft version removed: " + missing);
        } finally {
            if (outer == null) DRAWING.remove();
            else DRAWING.set(outer);
        }
    }

    /** {@code new SubmitNodeStorage()}: inside an old draw, the host's storage, which the host renders once the draw returns. */
    public static SubmitNodeStorage submitNodeStorage() {
        if (DRAWING.get() instanceof SubmitNodeStorage storage) return storage;
        return new SubmitNodeStorage();
    }

    /** The old {@code FeatureRenderDispatcher.getSubmitNodeStorage()}, answered the same way. */
    public static SubmitNodeStorage submitNodeStorage(FeatureRenderDispatcher dispatcher) {
        return submitNodeStorage();
    }

    /** The old dispatcher a draw built over its storage; the host renders that storage itself now. */
    public static FeatureRenderDispatcher featureRenderDispatcher(Object storage, Object models, Object buffers, Object atlases,
            Object outlines, Object crumbling, Object font, Object state) {
        return null;
    }

    /** The same dispatcher as 1.21.9 to 1.21.11 built it. */
    public static FeatureRenderDispatcher featureRenderDispatcher(Object storage, Object blocks, Object buffers, Object atlases,
            Object outlines, Object crumbling, Object font) {
        return null;
    }

    /** {@code FeatureRenderDispatcher.close()}, which skips the old dispatcher's null stand-in. */
    public static void close(FeatureRenderDispatcher dispatcher) {
        if (dispatcher != null) dispatcher.close();
    }

    /** The old {@code renderAllFeatures()}, which the host's own pass after the draw replaces. */
    public static void renderAllFeatures(FeatureRenderDispatcher dispatcher) {
    }
}
