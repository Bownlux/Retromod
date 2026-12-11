// Compile-only stub of a NeoForge host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.common.util;

import java.util.function.Supplier;

public final class Lazy<T> implements Supplier<T> {
    public static <T> Lazy<T> of(Supplier<T> supplier) { throw new UnsupportedOperationException(); }
    @Override public T get() { throw new UnsupportedOperationException(); }
}
