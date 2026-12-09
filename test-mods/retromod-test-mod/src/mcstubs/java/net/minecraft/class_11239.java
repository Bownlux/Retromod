/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.minecraft;

import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;

/**
 * Compile-time stand-in for 1.21.11's {@code PictureInPictureRenderer}, under its intermediary name, which this
 * 1.20.1 build cannot name otherwise. It is not packaged, so the test mod's renderer keeps the names a 1.21.9 to
 * 1.21.11 Fabric mod carries.
 */
public abstract class class_11239<T extends class_11256> implements AutoCloseable {

    /** {@code bufferSource}. */
    protected final VertexConsumerProvider.Immediate field_59933 = null;

    protected class_11239(VertexConsumerProvider.Immediate bufferSource) {
        throw new AssertionError("compile-time stand-in");
    }

    /** {@code getRenderStateClass()}. */
    public abstract Class<T> method_70903();

    /** {@code renderToTexture(state, poseStack)}. */
    protected abstract void method_70905(T state, MatrixStack poseStack);

    /** {@code getTextureLabel()}. */
    protected abstract String method_70906();

    @Override
    public void close() {
        throw new AssertionError("compile-time stand-in");
    }
}
