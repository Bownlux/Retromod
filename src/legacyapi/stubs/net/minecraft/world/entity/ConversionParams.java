// Compile-only stub of a 1.21.2 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.entity;

public final class ConversionParams {
    public boolean keepEquipment() { throw new UnsupportedOperationException(); }
    public static ConversionParams single(Mob mob, boolean keepEquipment, boolean preserveCanPickUpLoot) { throw new UnsupportedOperationException(); }

    public interface AfterConversion<T extends Mob> {
        void finalizeConversion(T mob);
    }
}
