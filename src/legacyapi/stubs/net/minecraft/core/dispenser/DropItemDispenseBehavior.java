// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.core.dispenser;

public class DropItemDispenseBehavior implements DispenseBehavior {
    public static final DropItemDispenseBehavior INSTANCE = null;
    private DropItemDispenseBehavior() {}
    public static net.minecraft.core.Direction spawnItem(BlockSource source, net.minecraft.world.item.ItemStack stack) { throw new UnsupportedOperationException(); }
    public static void spawnItem(net.minecraft.world.level.Level level, net.minecraft.world.item.ItemStack stack, int accuracy,
            net.minecraft.core.Direction direction, net.minecraft.core.Position position) { throw new UnsupportedOperationException(); }
    @Override public DispenseResult execute(BlockSource source, net.minecraft.world.item.ItemStack stack) { throw new UnsupportedOperationException(); }
    @Override public com.mojang.serialization.MapCodec<DropItemDispenseBehavior> codec() { throw new UnsupportedOperationException(); }
}
