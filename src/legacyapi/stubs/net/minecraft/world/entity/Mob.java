// Compile-only stub of a 1.21.11 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.entity;

public class Mob extends LivingEntity {
    protected Mob(EntityType<? extends Mob> type, net.minecraft.world.level.Level level) { throw new UnsupportedOperationException(); }
    public net.minecraft.world.entity.ai.control.MoveControl getMoveControl() { throw new UnsupportedOperationException(); }
    public boolean isSaddled() { throw new UnsupportedOperationException(); }
    public net.minecraft.world.item.ItemStack getBodyArmorItem() { throw new UnsupportedOperationException(); }
    public <T extends Mob> T convertTo(EntityType<T> type, ConversionParams params, ConversionParams.AfterConversion<T> after) { throw new UnsupportedOperationException(); }
}
