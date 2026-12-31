// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package com.mojang.serialization;

import com.mojang.datafixers.util.Pair;
import java.util.stream.Stream;

public interface DynamicOps<T> {
    default DataResult<String> getStringValue(T input) { throw new UnsupportedOperationException(); }
    <U> U convertTo(DynamicOps<U> outOps, T input);
    T createMap(Stream<Pair<T, T>> map);
    default T createByte(byte value) { throw new UnsupportedOperationException(); }
    default DataResult<Number> getNumberValue(T input) { throw new UnsupportedOperationException(); }
}
