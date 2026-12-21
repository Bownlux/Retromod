// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.transfer.v1.item;

import net.fabricmc.fabric.api.transfer.v1.storage.base.SingleSlotStorage;
import net.minecraft.world.inventory.AbstractContainerMenu;

public interface PlayerInventoryStorage {
    static SingleSlotStorage<ItemVariant> getCursorStorage(AbstractContainerMenu menu) { throw new UnsupportedOperationException(); }
}
