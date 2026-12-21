// Compile-only stub of a 26.3 and 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.input;

public interface InputWithModifiers {
    default boolean isLeft() { throw new UnsupportedOperationException(); }
    default boolean isRight() { throw new UnsupportedOperationException(); }
    default boolean hasShiftDown() { throw new UnsupportedOperationException(); }
    default boolean hasControlDownWithQuirk() { throw new UnsupportedOperationException(); }
    default boolean isSelectAll() { throw new UnsupportedOperationException(); }
    default boolean isCopy() { throw new UnsupportedOperationException(); }
    default boolean isPaste() { throw new UnsupportedOperationException(); }
    default boolean isCut() { throw new UnsupportedOperationException(); }
}
