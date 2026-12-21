/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.gui;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.WidgetTooltipHolder;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.client.gui.screens.social.EntityPortraitWidget;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;

/** 26.3's GUI calls that mods opened with an access widener, on the private 26.4 members that took their place. */
public final class LegacyPrivateGuiCalls {

    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();
    private static volatile java.lang.reflect.Field messages;

    private LegacyPrivateGuiCalls() {}

    /** {@code overlay.extractRenderState(graphics, width, scoreboard, objective)}: 26.4's private draw of the same list. */
    public static void extractRenderState(PlayerTabOverlay overlay, GuiGraphicsExtractor graphics, int width, Scoreboard scoreboard,
            Objective objective) {
        call(PlayerTabOverlay.class, "extractContents", new Class<?>[] {GuiGraphicsExtractor.class, int.class, Scoreboard.class,
                Objective.class}, overlay, graphics, width, scoreboard, objective);
    }

    /** {@code hud.extractOverlayMessage(graphics, tracker)}: 26.4 reads the frame's timing from the extractor. */
    public static void extractOverlayMessage(Hud hud, GuiGraphicsExtractor graphics, DeltaTracker tracker) {
        call(Hud.class, "extractOverlayMessage", new Class<?>[] {GuiGraphicsExtractor.class}, hud, graphics);
    }

    /** {@code InventoryScreen.extractRenderState(entity)}: the portrait widget's private render state for the entity. */
    public static EntityRenderState inventoryRenderState(LivingEntity entity) {
        return (EntityRenderState) call(EntityPortraitWidget.class, "extractRenderState", new Class<?>[] {Entity.class}, null,
                entity);
    }

    /** {@code holder.createTooltipPositioner(area, hovered, focused)}: 26.4 also asks whether the tooltip sits beside the cursor. */
    public static ClientTooltipPositioner createTooltipPositioner(WidgetTooltipHolder holder, ScreenRectangle area,
            boolean hovered, boolean focused) {
        Tooltip tooltip = holder.get();
        boolean besideCursor = tooltip != null && tooltip.besideCursor();
        return (ClientTooltipPositioner) call(WidgetTooltipHolder.class, "createTooltipPositioner", new Class<?>[] {
                ScreenRectangle.class, boolean.class, boolean.class, boolean.class}, holder, area, hovered, focused, besideCursor);
    }

    /** {@code tooltip.message}: 26.4 keeps a list of lines, which an old reader gets as one text with a break between lines. */
    @SuppressWarnings("unchecked")
    public static Component message(Tooltip tooltip) {
        List<Component> lines;
        try {
            java.lang.reflect.Field field = messages;
            if (field == null) {
                field = Tooltip.class.getDeclaredField("messages");
                field.setAccessible(true);
                messages = field;
            }
            lines = (List<Component>) field.get(tooltip);
        } catch (ReflectiveOperationException | RuntimeException unreachable) {
            LegacyLog.warnOnce("tooltip message", "Retromod could not read a tooltip's lines, so an old mod reads it as empty: "
                    + unreachable);
            return Component.empty();
        }
        if (lines == null || lines.isEmpty()) return Component.empty();
        if (lines.size() == 1) return lines.get(0);
        MutableComponent joined = Component.empty();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) joined.append("\n");
            joined.append(lines.get(i));
        }
        return joined;
    }

    // The 26.4 members are private, and the mod's access widener named the 26.3 ones.
    private static Object call(Class<?> owner, String name, Class<?>[] types, Object target, Object... args) {
        Method method = METHODS.computeIfAbsent(owner.getName() + '.' + name + types.length, key -> find(owner, name, types));
        if (method == null) return null;
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        } catch (IllegalAccessException unreachable) {
            return null;
        }
    }

    private static Method find(Class<?> owner, String name, Class<?>[] types) {
        try {
            Method method = owner.getDeclaredMethod(name, types);
            method.setAccessible(true);
            return method;
        } catch (ReflectiveOperationException | RuntimeException missing) {
            LegacyLog.warnOnce("gui call " + name, "This Minecraft version has no " + owner.getSimpleName() + "." + name
                    + " in the shape Retromod expects, so an old mod's call to it is skipped.");
            return null;
        }
    }
}
