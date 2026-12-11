// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.transfer.v1.storage;

import java.util.function.Predicate;

public final class StorageUtil {
    private StorageUtil() {}
    public static <T> T findStoredResource(Storage<T> storage) { throw new UnsupportedOperationException(); }
    public static <T> T findStoredResource(Storage<T> storage, Predicate<T> filter) { throw new UnsupportedOperationException(); }
    public static int getRedstoneSignal(Storage<?> storage) { throw new UnsupportedOperationException(); }
}
