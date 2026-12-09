/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.item;

import net.minecraft.util.CommonColors;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.component.FireworkExplosion;
import net.minecraft.world.level.block.ColorCollection;
import net.minecraft.world.level.material.MapColor;

/** 26.3's DyeColor color getters on 26.4, which keeps each color in a table keyed by dye. */
public final class LegacyDyeColors {

    private static volatile ColorCollection<Integer> textColors;

    private LegacyDyeColors() {}

    public static int textureDiffuseColor(DyeColor color) {
        return CommonColors.TEXTURE_TINT_COLORS.pick(color);
    }

    public static int fireworkColor(DyeColor color) {
        return FireworkExplosion.defaultFireworkTint(color);
    }

    public static MapColor mapColor(DyeColor color) {
        return MapColor.DYE_TO_DEFAULT_COLOR.pick(color);
    }

    public static MapColor terracottaColor(DyeColor color) {
        return MapColor.DYE_TO_TERRACOTTA_COLOR.pick(color);
    }

    public static DyeColor byFireworkColor(int fireworkColor) {
        for (DyeColor color : DyeColor.values()) {
            if (fireworkColor(color) == fireworkColor) return color;
        }
        return null;
    }

    /** The sign text color; 26.4 keeps that table only in the client's sign renderer. */
    public static int textColor(DyeColor color) {
        return textColors().pick(color);
    }

    // A dedicated server has no sign renderer; the texture tint is the nearest color it still knows.
    @SuppressWarnings("unchecked")
    private static ColorCollection<Integer> textColors() {
        ColorCollection<Integer> colors = textColors;
        if (colors != null) return colors;
        try {
            colors = (ColorCollection<Integer>) Class.forName("net.minecraft.client.renderer.blockentity.AbstractSignRenderer",
                    true, LegacyDyeColors.class.getClassLoader()).getField("BRIGHT_TEXT_COLORS").get(null);
        } catch (ReflectiveOperationException e) {
            colors = CommonColors.TEXTURE_TINT_COLORS;
        }
        textColors = colors;
        return colors;
    }
}
