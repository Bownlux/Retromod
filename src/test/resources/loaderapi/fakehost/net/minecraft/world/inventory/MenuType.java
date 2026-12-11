package net.minecraft.world.inventory;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.flag.FeatureFlagSet;

/** The constructor is public, as Fabric API's transitive access widener makes it on a real host. */
public class MenuType<T extends AbstractContainerMenu> {
    private final MenuSupplier<T> supplier;
    public final FeatureFlagSet flags;

    public MenuType(MenuSupplier<T> supplier, FeatureFlagSet flags) {
        this.supplier = supplier;
        this.flags = flags;
    }

    public T create(int syncId, Inventory inventory) { return supplier.create(syncId, inventory); }

    public interface MenuSupplier<T extends AbstractContainerMenu> {
        T create(int syncId, Inventory inventory);
    }
}
