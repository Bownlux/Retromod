/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.joml.Vector4fc;

import java.util.Optional;
import java.util.OptionalDouble;

/** 26.3's region clear of a color and depth texture on 26.4, which clears through a render pass over an area. */
public final class LegacyRegionClears {

    private LegacyRegionClears() {}

    /** {@code encoder.clearColorAndDepthTextures(color, clearColor, depth, clearDepth, x, y, width, height, mipLevel)}. */
    public static void clearColorAndDepthTextures(CommandEncoder encoder, GpuTexture color, Vector4fc clearColor, GpuTexture depth,
            double clearDepth, int x, int y, int width, int height, int mipLevel) {
        GpuDevice device = RenderSystem.tryGetDevice();
        // A pass with clear values clears only its render area on 26.4, as 26.3's scissored clear did.
        try (GpuTextureView colorView = device.createTextureView(color, mipLevel, 1);
                GpuTextureView depthView = device.createTextureView(depth, mipLevel, 1)) {
            RenderPass pass = encoder.createRenderPass(() -> "Retromod region clear", LegacyRenderPasses.layout(colorView, depthView),
                    colorView, Optional.of(clearColor), depthView, OptionalDouble.of(clearDepth),
                    new RenderPass.RenderArea(x, y, width, height));
            pass.close();
        }
    }
}
