package com.mojang.serialization;

import java.util.stream.Stream;

public abstract class MapCodec<A> {
    public abstract <T> Stream<T> keys(DynamicOps<T> ops);
    public abstract <T> DataResult<A> decode(DynamicOps<T> ops, MapLike<T> input);
    public abstract <T> RecordBuilder<T> encode(A input, DynamicOps<T> ops, RecordBuilder<T> prefix);
}
