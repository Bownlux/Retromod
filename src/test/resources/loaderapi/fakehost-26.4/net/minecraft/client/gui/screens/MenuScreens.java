package net.minecraft.client.gui.screens;

import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;

/** The 26.4 shape: register takes the client menu screen registry, and is public as Fabric API's access widener makes it. */
public class MenuScreens {
    public static <M extends AbstractContainerMenu, U extends Screen> void register(
            WritableRegistry<ScreenConstructor<?, ?>> registry, MenuType<? extends M> type, ScreenConstructor<M, U> constructor) {
        // The screen is filed under its menu type's id.
        Registry.register(registry, BuiltInRegistries.MENU.getKey(type), constructor);
    }

    public interface ScreenConstructor<T extends AbstractContainerMenu, U extends Screen> {
        U create(T menu, Inventory inventory, Component title);
    }
}
