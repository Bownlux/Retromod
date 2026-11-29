/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

/** Minecraft 1.20.1's reusable BufferBuilder, begun and ended by the mod, over the 1.21 builders a tesselator begins with their format. */
public class LegacyBufferBuilder extends BufferBuilder {

    // Every write goes to the builder begin() starts, so the parent's own memory is never used and one small buffer serves all.
    private static final ByteBufferBuilder UNUSED = new ByteBufferBuilder(256);

    private final Tesselator owner;
    private BufferBuilder current;

    public LegacyBufferBuilder(Tesselator owner) {
        super(UNUSED, VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        this.owner = owner;
    }

    /** {@code begin(mode, format)}: a host builder on the owner's memory; one the mod left unfinished is dropped first. */
    public void begin(VertexFormat.Mode mode, VertexFormat format) {
        if (current != null) owner.clear();
        current = owner.begin(mode, format);
    }

    public boolean building() {
        return current != null;
    }

    /** {@code end()}: the finished mesh, or null when no vertex was added; the old empty buffer drew nothing either. */
    public MeshData end() {
        BufferBuilder done = current();
        current = null;
        return done.build();
    }

    private BufferBuilder current() {
        if (current == null) throw new IllegalStateException("Not building!");
        return current;
    }

    @Override
    public MeshData build() {
        return end();
    }

    @Override
    public MeshData buildOrThrow() {
        MeshData mesh = end();
        if (mesh == null) throw new IllegalStateException("BufferBuilder was empty");
        return mesh;
    }

    // The vertex calls go to the begun builder; each returns this builder so a chained call comes back here.
    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        current().addVertex(x, y, z);
        return this;
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        current().setColor(red, green, blue, alpha);
        return this;
    }

    @Override
    public VertexConsumer setColor(int argb) {
        current().setColor(argb);
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        current().setUv(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        current().setUv1(u, v);
        return this;
    }

    @Override
    public VertexConsumer setOverlay(int overlay) {
        current().setOverlay(overlay);
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        current().setUv2(u, v);
        return this;
    }

    @Override
    public VertexConsumer setLight(int light) {
        current().setLight(light);
        return this;
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        current().setNormal(x, y, z);
        return this;
    }

    // Only 1.21.11 and newer builders have it; on older hosts this override is cut before the class is added to a mod.
    @Override
    public VertexConsumer setLineWidth(float width) {
        current().setLineWidth(width);
        return this;
    }

    @Override
    public void addVertex(float x, float y, float z, int argb, float u, float v, int overlay, int light, float normalX, float normalY,
            float normalZ) {
        current().addVertex(x, y, z, argb, u, v, overlay, light, normalX, normalY, normalZ);
    }
}
