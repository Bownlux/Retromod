// Compile-only stub of a 26.x host type for src/legacyapi; never packaged.
package net.minecraft.world.inventory;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;

public interface MenuConstructor {
    AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player);
}
