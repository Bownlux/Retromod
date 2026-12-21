package net.minecraft.client.core.registries;

import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;

/** 26.4 keeps the screen of each menu type in a client registry. */
public final class BuiltInClientRegistries {
    public static final Registry<MenuScreens.ScreenConstructor<?, ?>> MENU_SCREEN = new MappedRegistry<>();

    private BuiltInClientRegistries() {}
}
