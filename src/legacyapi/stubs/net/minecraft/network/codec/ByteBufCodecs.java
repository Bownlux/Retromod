// Compile-only stub of a 1.20.5 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.network.codec;

import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;

public interface ByteBufCodecs {
    StreamCodec<ByteBuf, CompoundTag> COMPOUND_TAG = null;
    // The host bounds B by ByteBuf; the bound does not change the descriptor.
    static <B, V, C extends java.util.Collection<V>> StreamCodec.CodecOperation<B, V, C> collection(java.util.function.IntFunction<C> factory) {
        throw new UnsupportedOperationException();
    }
    static <T> StreamCodec<ByteBuf, T> idMapper(java.util.function.IntFunction<T> byId, java.util.function.ToIntFunction<T> toId) {
        throw new UnsupportedOperationException();
    }
    static <B, L, R> StreamCodec<B, com.mojang.datafixers.util.Either<L, R>> either(StreamCodec<? super B, L> left,
            StreamCodec<? super B, R> right) { throw new UnsupportedOperationException(); }
}
