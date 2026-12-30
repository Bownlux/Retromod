// Compile-only stub of the Guava type Minecraft ships, for src/legacyapi; never packaged.
package com.google.common.collect;

import java.util.AbstractList;
import java.util.Collection;

public abstract class ImmutableList<E> extends AbstractList<E> {
    public static <E> Builder<E> builder() { throw new UnsupportedOperationException(); }
    public static final class Builder<E> {
        public Builder<E> add(E element) { throw new UnsupportedOperationException(); }
        public ImmutableList<E> build() { throw new UnsupportedOperationException(); }
    }
    public static <E> ImmutableList<E> copyOf(Collection<? extends E> elements) { throw new UnsupportedOperationException(); }
}
