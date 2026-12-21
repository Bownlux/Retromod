package net.minecraft.client.gui.screens;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;

import java.util.HashMap;
import java.util.Map;

/** register is public, as Fabric API's transitive access widener makes it on a real 26.1 to 26.3 host. */
public class MenuScreens {
    public static final Map<MenuType<?>, ScreenConstructor<?, ?>> SCREENS = new HashMap<>();

    public static <M extends AbstractContainerMenu, U extends Screen> void register(MenuType<? extends M> type,
            ScreenConstructor<M, U> constructor) {
        SCREENS.put(type, constructor);
    }

    public interface ScreenConstructor<T extends AbstractContainerMenu, U extends Screen> {
        U create(T menu, Inventory inventory, Component title);
    }
}
