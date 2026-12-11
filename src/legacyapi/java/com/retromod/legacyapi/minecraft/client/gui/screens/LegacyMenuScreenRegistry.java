/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.screens;

import com.retromod.legacyapi.minecraft.client.LegacyClientRegistryWrites;
import com.retromod.shim.common.embedded.LegacyLog;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.MenuType;

/** 26.3's {@code MenuScreens.register} on 26.4, where each menu type's screen is a client registry entry under the type's id. */
public final class LegacyMenuScreenRegistry {

    private LegacyMenuScreenRegistry() {}

    /** {@code MenuScreens.register(type, constructor)}: files the screen under the menu type's id, as 26.4's own bootstrap does. */
    public static void register(MenuType<?> type, MenuScreens.ScreenConstructor<?, ?> constructor) {
        Identifier id = BuiltInRegistries.MENU.getKey(type);
        // 26.3 kept the screen by the menu object, so a menu type the mod never registered still had one.
        if (id == null) {
            LegacyLog.warnOnce("menu screen " + type, "An old mod registered a screen for a menu type that is not in the "
                    + "menu registry, so 26.4 has no id to file it under and that menu opens no screen.");
            return;
        }
        LegacyClientRegistryWrites.register(BuiltInClientRegistries.MENU_SCREEN, id, constructor, "menu screen");
    }
}
