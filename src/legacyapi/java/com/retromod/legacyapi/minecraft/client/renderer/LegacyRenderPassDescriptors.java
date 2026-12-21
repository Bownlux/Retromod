/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.RenderPassLayouts;
import org.joml.Vector4fc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/** 26.3's render pass descriptor builder on 26.4, whose builder needs the layout first: attachments are kept until build. */
public final class LegacyRenderPassDescriptors {

    // The attachments each 26.3-style builder collected, dropped once it builds.
    private static final Map<RenderPassDescriptor.Builder, Attachments> PENDING = Collections.synchronizedMap(new WeakHashMap<>());

    private LegacyRenderPassDescriptors() {}

    /** 26.3's {@code RenderPassDescriptor.builder(label)}; the host builder it returns only stands for the pass until build. */
    public static RenderPassDescriptor.Builder builder(Supplier<String> label) {
        RenderPassDescriptor.Builder builder = new RenderPassDescriptor.Builder(label, RenderPassLayouts.COLOR_ONLY);
        PENDING.put(builder, new Attachments(label));
        return builder;
    }

    public static RenderPassDescriptor.Builder withColorAttachment(RenderPassDescriptor.Builder builder, GpuTextureView view) {
        return withColorAttachment(builder, view, Optional.empty());
    }

    public static RenderPassDescriptor.Builder withColorAttachment(RenderPassDescriptor.Builder builder, GpuTextureView view,
            Optional<Vector4fc> clear) {
        attachments(builder).colors.add(new Color(view, clear));
        return builder;
    }

    /** 26.3 held a color slot open here; a 26.4 layout has no empty slots, so the call adds nothing. */
    public static RenderPassDescriptor.Builder withUnusedColorAttachment(RenderPassDescriptor.Builder builder) {
        attachments(builder);
        return builder;
    }

    public static RenderPassDescriptor.Builder withDepthAttachment(RenderPassDescriptor.Builder builder, GpuTextureView view) {
        return withDepthAttachment(builder, view, OptionalDouble.empty());
    }

    public static RenderPassDescriptor.Builder withDepthAttachment(RenderPassDescriptor.Builder builder, GpuTextureView view,
            OptionalDouble clear) {
        Attachments attachments = attachments(builder);
        attachments.depth = view;
        attachments.depthClear = clear;
        return builder;
    }

    public static RenderPassDescriptor.Builder withRenderArea(RenderPassDescriptor.Builder builder, RenderPass.RenderArea area) {
        attachments(builder).area = area;
        return builder;
    }

    /** Builds a 26.4 descriptor whose layout is made from the collected attachments' formats, colors first. */
    public static RenderPassDescriptor build(RenderPassDescriptor.Builder builder) {
        Attachments attachments = PENDING.remove(builder);
        // A builder made by 26.4 code already has its layout and attachments.
        if (attachments == null) return builder.build();
        List<GpuFormat> formats = new ArrayList<>();
        for (Color color : attachments.colors) formats.add(color.view.texture().getFormat());
        if (attachments.depth != null) formats.add(attachments.depth.texture().getFormat());
        RenderPassDescriptor.Builder real = RenderPassDescriptor.builder(attachments.label,
                LegacyRenderPasses.layout(formats.toArray(new GpuFormat[0])));
        for (Color color : attachments.colors) {
            if (color.clear.isPresent()) {
                real.withAttachment(color.view, color.clear.get());
            } else {
                real.withAttachment(color.view);
            }
        }
        if (attachments.depth != null) {
            if (attachments.depthClear.isPresent()) {
                real.withAttachment(attachments.depth, (float) attachments.depthClear.getAsDouble());
            } else {
                real.withAttachment(attachments.depth);
            }
        }
        return attachments.area != null ? real.build(attachments.area) : real.build();
    }

    private static Attachments attachments(RenderPassDescriptor.Builder builder) {
        synchronized (PENDING) {
            Attachments attachments = PENDING.get(builder);
            if (attachments == null) {
                throw new IllegalStateException("Retromod can add a 26.3 attachment only to a builder from RenderPassDescriptor.builder(label)");
            }
            return attachments;
        }
    }

    private record Color(GpuTextureView view, Optional<Vector4fc> clear) {}

    private static final class Attachments {
        final Supplier<String> label;
        final List<Color> colors = new ArrayList<>();
        GpuTextureView depth;
        OptionalDouble depthClear = OptionalDouble.empty();
        RenderPass.RenderArea area;

        Attachments(Supplier<String> label) {
            this.label = label;
        }
    }
}
