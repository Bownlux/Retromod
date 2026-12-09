package net.minecraft.world;

/** The 1.21.2 and newer result shape: an interface with one class per kind. */
public interface InteractionResult {
    Success SUCCESS = new Success(true);
    Success CONSUME = new Success(true);
    Success SUCCESS_SERVER = new Success(true);
    Fail FAIL = new Fail();
    Pass PASS = new Pass();
    TryEmptyHandInteraction TRY_WITH_EMPTY_HAND = new TryEmptyHandInteraction();

    default boolean consumesAction() {
        return false;
    }

    final class Success implements InteractionResult {
        private final boolean consumes;
        Success(boolean consumes) { this.consumes = consumes; }
        @Override public boolean consumesAction() { return consumes; }
    }

    final class Fail implements InteractionResult {}

    final class Pass implements InteractionResult {}

    final class TryEmptyHandInteraction implements InteractionResult {}
}
