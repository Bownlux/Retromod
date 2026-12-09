/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.minecraft;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.render.OutlineVertexConsumerProvider;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.BlockRenderManager;

/** Compile-time stand-in for 1.21.11's {@code FeatureRenderDispatcher}, which a renderer built over its own storage; not packaged. */
public class class_11684 implements AutoCloseable {

    public class_11684(class_11661 storage, BlockRenderManager blocks, VertexConsumerProvider.Immediate buffers, class_11697 atlases,
            OutlineVertexConsumerProvider outlines, VertexConsumerProvider.Immediate crumbling, TextRenderer font) {
        throw new AssertionError("compile-time stand-in");
    }

    /** {@code renderAllFeatures()}. */
    public void method_73002() {
        throw new AssertionError("compile-time stand-in");
    }

    @Override
    public void close() {
        throw new AssertionError("compile-time stand-in");
    }
}
