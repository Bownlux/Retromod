/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.registries;

import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;

/** NeoForge 26.3's menu screen event, posted while NeoForge 26.4 fills the menu screen registry. */
public class LegacyMenuScreensEvent extends LegacyRegistryEvent {

    LegacyMenuScreensEvent() {}

    /** {@code register(menuType, constructor)}: the screen is keyed by its menu type's id. */
    public <M extends AbstractContainerMenu, U> void register(MenuType<? extends M> type,
            MenuScreens.ScreenConstructor<M, U> constructor) {
        addByType(ClientRegistries.MENU_SCREEN, BuiltInRegistries.MENU, type, constructor);
    }
}
