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

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 26.3's DyeColor color getters and fields on 26.4, which keeps each color in a table keyed by dye. */
public final class LegacyDyeColors {

    private static volatile ColorCollection<Integer> textColors;
    // Colors a mod wrote into the old fields, which old reads answer with. 26.4's own tables are records and stay vanilla.
    private static final Map<DyeColor, Integer> WRITTEN_DIFFUSE = new ConcurrentHashMap<>();
    private static final Map<DyeColor, Integer> WRITTEN_FIREWORK = new ConcurrentHashMap<>();
    private static final Map<DyeColor, Integer> WRITTEN_TEXT = new ConcurrentHashMap<>();

    private LegacyDyeColors() {}

    public static int textureDiffuseColor(DyeColor color) {
        Integer written = WRITTEN_DIFFUSE.get(color);
        return written != null ? written : CommonColors.TEXTURE_TINT_COLORS.pick(color);
    }

    public static int fireworkColor(DyeColor color) {
        Integer written = WRITTEN_FIREWORK.get(color);
        return written != null ? written : FireworkExplosion.defaultFireworkTint(color);
    }

    /** A write of the old {@code textureDiffuseColor} field. */
    public static void setTextureDiffuseColor(DyeColor color, int value) {
        WRITTEN_DIFFUSE.put(color, value);
    }

    /** A write of the old {@code fireworkColor} field. */
    public static void setFireworkColor(DyeColor color, int value) {
        WRITTEN_FIREWORK.put(color, value);
    }

    /** A write of the old {@code textColor} field. */
    public static void setTextColor(DyeColor color, int value) {
        WRITTEN_TEXT.put(color, value);
    }

    public static MapColor mapColor(DyeColor color) {
        return MapColor.DYE_TO_DEFAULT_COLOR.pick(color);
    }

    public static MapColor terracottaColor(DyeColor color) {
        return MapColor.DYE_TO_TERRACOTTA_COLOR.pick(color);
    }

    // 26.3 built this lookup once from vanilla's colors, so a written firework color never changed it.
    public static DyeColor byFireworkColor(int fireworkColor) {
        for (DyeColor color : DyeColor.values()) {
            if (FireworkExplosion.defaultFireworkTint(color) == fireworkColor) return color;
        }
        return null;
    }

    /** The sign text color; 26.4 keeps that table only in the client's sign renderer. */
    public static int textColor(DyeColor color) {
        Integer written = WRITTEN_TEXT.get(color);
        return written != null ? written : textColors().pick(color);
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
