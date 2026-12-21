/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.color;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.color.ColorLerper;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.ColorCollection;

/** 26.3's {@code ColorLerper.Type.colorByDye} map on 26.4, which keeps one color per dye in a color collection. */
public final class LegacyColorLerpers {

    private static volatile Field colors;

    private LegacyColorLerpers() {}

    /** {@code type.colorByDye}: a copy of the colors by dye, as a mod reads them to keep or change them. */
    @SuppressWarnings("unchecked")
    public static Map<DyeColor, Integer> colorByDye(ColorLerper.Type type) {
        Map<DyeColor, Integer> byDye = new LinkedHashMap<>();
        ColorCollection<Integer> current = (ColorCollection<Integer>) read(type);
        if (current == null) return byDye;
        for (DyeColor dye : DyeColor.values()) byDye.put(dye, current.pick(dye));
        return byDye;
    }

    /** {@code type.colorByDye = colors}: the type lerps between these colors from now on; a dye left out keeps its color. */
    @SuppressWarnings("unchecked")
    public static void setColorByDye(ColorLerper.Type type, Map<DyeColor, Integer> byDye) {
        ColorCollection<Integer> current = (ColorCollection<Integer>) read(type);
        if (current == null || byDye == null) return;
        ColorCollection<Integer> replaced = ColorCollection.VALUES.map(dye -> {
            Integer color = byDye.get(dye);
            return color != null ? color : current.pick(dye);
        });
        try {
            field().set(type, replaced);
        } catch (ReflectiveOperationException | RuntimeException closed) {
            LegacyLog.warnOnce("color lerper write", "Retromod could not change the " + type + " colors for an old mod: " + closed);
        }
    }

    private static Object read(ColorLerper.Type type) {
        try {
            return field().get(type);
        } catch (ReflectiveOperationException | RuntimeException closed) {
            LegacyLog.warnOnce("color lerper read", "Retromod could not read the " + type + " colors for an old mod: " + closed);
            return null;
        }
    }

    // The colors are private and final; the old field was too, and mods opened it with an access widener.
    private static Field field() throws NoSuchFieldException {
        Field field = colors;
        if (field == null) {
            field = ColorLerper.Type.class.getDeclaredField("colors");
            field.setAccessible(true);
            colors = field;
        }
        return field;
    }
}
