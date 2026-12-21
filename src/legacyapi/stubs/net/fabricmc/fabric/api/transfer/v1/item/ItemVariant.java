// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.transfer.v1.item;

import net.fabricmc.fabric.api.transfer.v1.storage.TransferVariant;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ItemLike;

public interface ItemVariant extends TransferVariant<Item> {
    static ItemVariant blank() { throw new UnsupportedOperationException(); }
    static ItemVariant of(ItemLike item) { throw new UnsupportedOperationException(); }
    static ItemVariant of(ItemLike item, DataComponentPatch components) { throw new UnsupportedOperationException(); }
    Item getItem();
}
