// Compile-only stub of a 26.1 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world;

// A sealed interface on the host, whose results are records.
public interface InteractionResult {
    Success SUCCESS = null;
    Fail FAIL = null;
    Pass PASS = null;

    enum SwingSource { PREDICTED }

    default boolean consumesAction() { throw new UnsupportedOperationException(); }

    final class Success implements InteractionResult {
        private Success() {}
    }

    final class Fail implements InteractionResult {
        private Fail() {}
    }

    final class Pass implements InteractionResult {
        private Pass() {}
    }
}
