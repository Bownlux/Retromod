// Compile-only stub of a 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.storage;

import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

public class SavedDataStorage {
    public <T extends SavedData> T computeIfAbsent(SavedDataType<T> type) { throw new UnsupportedOperationException(); }
    public <T extends SavedData> T get(SavedDataType<T> type) { throw new UnsupportedOperationException(); }
    public <T extends SavedData> void set(SavedDataType<T> type, T data) { throw new UnsupportedOperationException(); }
}
