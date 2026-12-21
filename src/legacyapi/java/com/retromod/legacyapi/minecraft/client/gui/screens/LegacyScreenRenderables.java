/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui.screens;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;

/** 26.3's {@code Screen.addRenderableOnly} on 26.4, which removed it but still draws the screen's renderables list. */
public final class LegacyScreenRenderables {

    private static volatile Field renderables;

    private LegacyScreenRenderables() {}

    /** {@code screen.addRenderableOnly(renderable)}: draws it with the screen's widgets, without input or narration. */
    public static Renderable addRenderableOnly(Screen screen, Renderable renderable) {
        List<Renderable> list = renderables(screen);
        if (list == null) {
            LegacyLog.warnOnce("screen renderables", "Retromod could not reach the list a screen draws, so an old mod's "
                    + "extra drawing on " + screen.getClass().getName() + " does not show.");
        } else {
            list.add(renderable);
        }
        return renderable;
    }

    // The list is private on every host; a host that renamed it answers null rather than failing the screen's setup.
    @SuppressWarnings("unchecked")
    private static List<Renderable> renderables(Screen screen) {
        try {
            Field field = renderables;
            if (field == null) {
                field = Screen.class.getDeclaredField("renderables");
                field.setAccessible(true);
                renderables = field;
            }
            return (List<Renderable>) field.get(screen);
        } catch (ReflectiveOperationException | RuntimeException unreachable) {
            return null;
        }
    }
}
