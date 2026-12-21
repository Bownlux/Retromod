// Compile-only stub of a 1.21 to 26.4 host type for src/legacyapi; never packaged.
package com.mojang.blaze3d.vertex;

import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import java.nio.ByteBuffer;

// The members below the close method are the 26.4 shape.
public class MeshData implements AutoCloseable {
    public void close() { throw new UnsupportedOperationException(); }
    public static void decodeQuadCentroids(ByteBuffer vertices, int vertexCount, VertexFormat format, CompactVectorArray centers,
            int offset) {
        throw new UnsupportedOperationException();
    }
    public ByteBuffer vertexBuffer() { throw new UnsupportedOperationException(); }
    public DrawState drawState() { throw new UnsupportedOperationException(); }

    public static final class DrawState {
        public DrawState(int vertexCount, int indexCount, PrimitiveTopology topology, IndexType indexType) {
            throw new UnsupportedOperationException();
        }
        public int vertexCount() { throw new UnsupportedOperationException(); }
        public PrimitiveTopology primitiveTopology() { throw new UnsupportedOperationException(); }
        public IndexType indexType() { throw new UnsupportedOperationException(); }
    }

    public static final class SortState {
        public SortState(CompactVectorArray centers, IndexType indexType) { throw new UnsupportedOperationException(); }
        public ByteBufferBuilder.Result buildSortedIndexBuffer(ByteBufferBuilder buffer, VertexSorting sorting) {
            throw new UnsupportedOperationException();
        }
    }
}
