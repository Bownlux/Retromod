/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.CompactVectorArray;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

/** 26.3's mesh sort and draw state format on 26.4, whose draw state no longer carries the vertex format. */
public final class LegacyMeshes {

    private static final int QUAD = 4;
    private static final int FLOAT = 4;
    // The format of each mesh an old builder built, by its draw state.
    private static final Formats FORMATS = new Formats();
    private static volatile Field builderFormat;
    private static volatile Field meshIndexBuffer;

    private LegacyMeshes() {}

    /** {@code builder.build()}: the host's mesh, with its draw state remembered against the builder's format. */
    public static MeshData build(BufferBuilder builder) {
        return remember(builder, builder.build());
    }

    /** {@code builder.buildOrThrow()}, the same way. */
    public static MeshData buildOrThrow(BufferBuilder builder) {
        return remember(builder, builder.buildOrThrow());
    }

    /** {@code new DrawState(format, vertices, indices, topology, indexType)}: 26.4's draw state, with the format remembered. */
    public static MeshData.DrawState drawState(VertexFormat format, int vertexCount, int indexCount, PrimitiveTopology topology,
            IndexType indexType) {
        MeshData.DrawState state = new MeshData.DrawState(vertexCount, indexCount, topology, indexType);
        if (format != null) FORMATS.put(state, format);
        return state;
    }

    /** {@code drawState.format()}: the format the state was built with, or null when Retromod did not see it built. */
    public static VertexFormat format(MeshData.DrawState state) {
        VertexFormat format = FORMATS.get(state);
        if (format == null) {
            LegacyLog.warnOnce("mesh format", "An old mod asked a mesh for its vertex format, which 26.4 no longer keeps, and "
                    + "Retromod did not see that mesh built, so the mod got none.");
        }
        return format;
    }

    /** {@code mesh.sortQuads(buffer, sorting)}: 26.3's sort by quad centers in the mesh's own format, which 26.4 does only for terrain. */
    public static MeshData.SortState sortQuads(MeshData mesh, ByteBufferBuilder buffer, VertexSorting sorting) {
        MeshData.DrawState state = mesh.drawState();
        if (state.primitiveTopology() != PrimitiveTopology.QUADS) return null;
        CompactVectorArray centers = new CompactVectorArray(state.vertexCount() / QUAD);
        VertexFormat format = FORMATS.get(state);
        if (format != null) {
            MeshData.decodeQuadCentroids(mesh.vertexBuffer(), state.vertexCount(), format, centers, 0);
        } else {
            // Every vanilla format starts with the position, so a mesh built out of sight is read that way.
            readCentersAtStart(mesh.vertexBuffer(), state.vertexCount(), centers);
        }
        MeshData.SortState sort = new MeshData.SortState(centers, state.indexType());
        // 26.3 kept the sorted index buffer on the mesh, where the mod's draw reads it back.
        attachIndexBuffer(mesh, sort.buildSortedIndexBuffer(buffer, sorting));
        return sort;
    }

    private static MeshData remember(BufferBuilder builder, MeshData mesh) {
        if (mesh == null) return null;
        Object format = read(builderField(), builder);
        if (format instanceof VertexFormat known) FORMATS.put(mesh.drawState(), known);
        return mesh;
    }

    // The center of each quad as the mean of its four corners, with each vertex's first three floats as its position.
    private static void readCentersAtStart(ByteBuffer vertices, int vertexCount, CompactVectorArray centers) {
        int stride = vertexCount == 0 ? 0 : vertices.remaining() / vertexCount;
        int start = vertices.position();
        for (int quad = 0; quad < vertexCount / QUAD; quad++) {
            float x = 0, y = 0, z = 0;
            for (int corner = 0; corner < QUAD; corner++) {
                int at = start + (quad * QUAD + corner) * stride;
                x += vertices.getFloat(at);
                y += vertices.getFloat(at + FLOAT);
                z += vertices.getFloat(at + 2 * FLOAT);
            }
            centers.set(quad, x / QUAD, y / QUAD, z / QUAD);
        }
    }

    private static void attachIndexBuffer(MeshData mesh, Object indices) {
        Field field = meshField();
        try {
            if (field != null) {
                field.set(mesh, indices);
                return;
            }
        } catch (ReflectiveOperationException | RuntimeException closed) {
            // Reported below.
        }
        LegacyLog.warnOnce("mesh index buffer", "Retromod sorted an old mod's mesh but could not attach the sorted indices, "
                + "so its see-through quads draw unsorted.");
    }

    private static Field builderField() {
        Field field = builderFormat;
        if (field == null) builderFormat = field = field(BufferBuilder.class, "format");
        return field;
    }

    private static Field meshField() {
        Field field = meshIndexBuffer;
        if (field == null) meshIndexBuffer = field = field(MeshData.class, "indexBuffer");
        return field;
    }

    private static Field field(Class<?> owner, String name) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException absent) {
            return null;
        }
    }

    private static Object read(Field field, Object owner) {
        try {
            return field == null ? null : field.get(owner);
        } catch (ReflectiveOperationException | RuntimeException closed) {
            return null;
        }
    }

    /** A map from an object, by identity and held weakly, to a format; a draw state lives as long as its mesh. */
    static final class Formats {
        private final ReferenceQueue<Object> queue = new ReferenceQueue<>();
        private final Map<Key, VertexFormat> formats = new HashMap<>();

        synchronized void put(Object owner, VertexFormat format) {
            expunge();
            formats.put(new Key(owner, queue), format);
        }

        synchronized VertexFormat get(Object owner) {
            expunge();
            return formats.get(new Key(owner, null));
        }

        private void expunge() {
            for (Reference<?> gone; (gone = queue.poll()) != null; ) formats.remove(gone);
        }

        private static final class Key extends WeakReference<Object> {
            private final int hash;

            Key(Object owner, ReferenceQueue<Object> queue) {
                super(owner, queue);
                hash = System.identityHashCode(owner);
            }

            @Override
            public int hashCode() {
                return hash;
            }

            @Override
            public boolean equals(Object other) {
                if (this == other) return true;
                return other instanceof Key key && key.get() != null && key.get() == get();
            }
        }
    }
}
