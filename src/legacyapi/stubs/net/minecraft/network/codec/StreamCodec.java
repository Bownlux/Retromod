// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.network.codec;

public interface StreamCodec<B, V> extends StreamEncoder<B, V>, StreamDecoder<B, V> {
    static <B, V> StreamCodec<B, V> of(StreamEncoder<B, V> encoder, StreamDecoder<B, V> decoder) { throw new UnsupportedOperationException(); }
    default <O> StreamCodec<B, O> apply(CodecOperation<B, V, O> operation) { throw new UnsupportedOperationException(); }

    interface CodecOperation<B, S, T> {
        StreamCodec<B, T> apply(StreamCodec<B, S> codec);
    }

    default <O> StreamCodec<B, O> map(java.util.function.Function<? super V, ? extends O> to,
            java.util.function.Function<? super O, ? extends V> from) { throw new UnsupportedOperationException(); }
}
