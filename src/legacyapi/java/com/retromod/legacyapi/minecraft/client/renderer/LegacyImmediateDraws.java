/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;

/** Minecraft 1.20.1's immediate draws on the 1.21 hosts that still have BufferUploader. */
public final class LegacyImmediateDraws {

    private LegacyImmediateDraws() {}

    /** {@code BufferUploader.drawWithShader(buffer)}: an empty old buffer drew nothing, and 1.21 gives no mesh for it. */
    public static void drawWithShader(MeshData mesh) {
        if (mesh != null) BufferUploader.drawWithShader(mesh);
    }

    /** {@code BufferUploader.draw(buffer)}, the same way. */
    public static void draw(MeshData mesh) {
        if (mesh != null) BufferUploader.draw(mesh);
    }

    /** {@code tesselator.end()}: draws what the tesselator's old builder holds with the current shader. */
    public static void end(Tesselator tesselator) {
        drawWithShader(LegacyImmediateBuilders.end(LegacyImmediateBuilders.getBuilder(tesselator)));
    }
}
