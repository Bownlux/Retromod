// Compile-only stub of a NeoForge 26.x host type for src/legacyapi; never packaged.
package net.minecraft.world;

import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MenuConstructor;
import net.neoforged.neoforge.common.extensions.IMenuProviderExtension;

// NeoForge patches its extension onto the vanilla interface.
public interface MenuProvider extends MenuConstructor, IMenuProviderExtension {
    Component getDisplayName();
}
