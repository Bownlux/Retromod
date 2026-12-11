// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.core.dispenser;

import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;

public interface DispenseBehavior {
    static ItemStack dispense(Iterable<DispenseBehavior> behaviors, BlockSource source, ItemStack stack) { throw new UnsupportedOperationException(); }
    DispenseResult execute(BlockSource source, ItemStack stack);
    default void playSuccessSound(BlockSource source) { throw new UnsupportedOperationException(); }
    default void playFailureSound(BlockSource source) { throw new UnsupportedOperationException(); }
    default void playAnimation(BlockSource source, Direction direction) { throw new UnsupportedOperationException(); }
    static void playDefaultAnimation(BlockSource source, Direction direction) { throw new UnsupportedOperationException(); }
    static DispenseResult consumeWithRemainder(BlockSource source, ItemStack stack, ItemStack remainder) { throw new UnsupportedOperationException(); }
    com.mojang.serialization.MapCodec<? extends DispenseBehavior> codec();

    interface DispenseResult {
        boolean shouldStop();
        static Success success(ItemStack remaining) { throw new UnsupportedOperationException(); }
        static Failure failure() { throw new UnsupportedOperationException(); }
        static StoppingFailure stoppingFailure() { throw new UnsupportedOperationException(); }

        final class Success implements DispenseResult {
            public ItemStack remaining() { throw new UnsupportedOperationException(); }
            @Override public boolean shouldStop() { throw new UnsupportedOperationException(); }
        }

        final class Failure implements DispenseResult {
            @Override public boolean shouldStop() { throw new UnsupportedOperationException(); }
        }

        final class StoppingFailure implements DispenseResult {
            @Override public boolean shouldStop() { throw new UnsupportedOperationException(); }
        }
    }
}
