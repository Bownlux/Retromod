// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.transfer.v1.context;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;

public interface ContainerItemContext {
    static ContainerItemContext ofPlayerCursor(Player player, AbstractContainerMenu menu) { throw new UnsupportedOperationException(); }
}
