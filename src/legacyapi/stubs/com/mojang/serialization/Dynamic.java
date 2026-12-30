// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package com.mojang.serialization;

public class Dynamic<T> {
    public Dynamic(DynamicOps<T> ops, T value) { throw new UnsupportedOperationException(); }
    public T getValue() { throw new UnsupportedOperationException(); }
    public DataResult<String> asString() { throw new UnsupportedOperationException(); }
}
