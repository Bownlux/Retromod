/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.retromod.shim.common.embedded.LegacyLog;
import net.minecraft.client.renderer.MultiBufferSource;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Minecraft 1.20.1's immediate drawing calls on a tesselator and its builder, for 1.21 to 26.1 hosts. */
public final class LegacyImmediateBuilders {

    // Each tesselator keeps one old builder, as 1.20.1's getBuilder() handed out the same one every time.
    private static final Map<Tesselator, LegacyBufferBuilder> BUILDERS = Collections.synchronizedMap(new WeakHashMap<>());
    // The memory behind a buffer source made from an old builder, one per builder, as the old source drew through that builder.
    private static final Map<BufferBuilder, ByteBufferBuilder> SOURCE_MEMORY = Collections.synchronizedMap(new WeakHashMap<>());
    // The size the game gives its own buffer sources.
    private static final int SOURCE_CAPACITY = 786432;

    private LegacyImmediateBuilders() {}

    /** {@code tesselator.getBuilder()}. */
    public static BufferBuilder getBuilder(Tesselator tesselator) {
        return BUILDERS.computeIfAbsent(tesselator, LegacyBufferBuilder::new);
    }

    /** {@code new BufferBuilder(capacity)}: an old builder over a tesselator of that size. */
    public static BufferBuilder newBuilder(int capacity) {
        return new LegacyBufferBuilder(new Tesselator(capacity));
    }

    /** {@code builder.begin(mode, format)}; a builder the host made has its mode and format already, so it has nothing to start. */
    public static void begin(BufferBuilder builder, VertexFormat.Mode mode, VertexFormat format) {
        if (builder instanceof LegacyBufferBuilder old) old.begin(mode, format);
    }

    /** {@code builder.building()}; a builder the host made is building from the start. */
    public static boolean building(BufferBuilder builder) {
        return !(builder instanceof LegacyBufferBuilder old) || old.building();
    }

    /** {@code builder.end()}: the finished mesh, or null for an empty one. */
    public static MeshData end(BufferBuilder builder) {
        return builder instanceof LegacyBufferBuilder old ? old.end() : builder.build();
    }

    /** {@code MultiBufferSource.immediate(builder)}: a buffer source over the memory kept for that builder. */
    public static MultiBufferSource.BufferSource immediate(BufferBuilder builder) {
        return MultiBufferSource.immediate(SOURCE_MEMORY.computeIfAbsent(builder, unused -> new ByteBufferBuilder(SOURCE_CAPACITY)));
    }

    /** {@code tesselator.end()} on a host without the old immediate draw: the mesh is closed, not drawn, and that is logged once. */
    public static void endUndrawn(Tesselator tesselator) {
        MeshData mesh = end(getBuilder(tesselator));
        if (mesh == null) return;
        mesh.close();
        LegacyLog.warnOnce("tesselator-end-skip", "An old mod drew through Tesselator.end(), which this Minecraft version cannot "
                + "draw any more. Retromod skips that drawing, so part of the mod's rendering is missing.");
    }
}
