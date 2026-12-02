// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.entity.player;

public class StackedContents<T> {
    public void account(T item, int count) { throw new UnsupportedOperationException(); }

    public interface Output<T> {
        void accept(T item);
    }
}
