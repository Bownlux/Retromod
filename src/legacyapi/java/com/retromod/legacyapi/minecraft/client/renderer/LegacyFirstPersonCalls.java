/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.renderer;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** 26.3's first-person map hand and player arm draws on 26.4, which renamed both to submit and gave the arm its hand. */
public final class LegacyFirstPersonCalls {

    private static final String RENDERER = "net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer";
    private static volatile Method mapHand;
    private static volatile Method playerArm;
    private static volatile Field avatar;
    private static volatile Field mainArm;

    private LegacyFirstPersonCalls() {}

    /** {@code renderer.renderMapHand(pose, collector, light, arm, state)}. */
    public static void renderMapHand(Object renderer, Object pose, Object collector, int light, Object arm, Object state) {
        Method method = mapHand;
        if (method == null) mapHand = method = privateMethod(renderer.getClass(), "submitMapHand", 5);
        invoke(method, renderer, pose, collector, light, arm, state);
    }

    /** {@code renderer.renderPlayerArm(pose, collector, light, height, swing, arm, state)}: the hand is the arm's own. */
    public static void renderPlayerArm(Object renderer, Object pose, Object collector, int light, float height, float swing,
            Object arm, Object state) {
        Method method = playerArm;
        if (method == null) playerArm = method = privateMethod(renderer.getClass(), "submitPlayerArm", 8);
        invoke(method, renderer, pose, collector, light, height, swing, handOf(method, arm, state), arm, state);
    }

    // The main hand for the player's main arm and the off hand for the other, as 26.4 pairs them when it draws an arm.
    private static Object handOf(Method arm, Object side, Object state) {
        Object[] hands = arm.getParameterTypes()[5].getEnumConstants();
        try {
            Field avatarField = avatar;
            if (avatarField == null) avatar = avatarField = state.getClass().getField("avatarRenderState");
            Object player = avatarField.get(state);
            Field mainField = mainArm;
            if (mainField == null && player != null) mainArm = mainField = player.getClass().getField("mainArm");
            Object main = player == null ? null : mainField.get(player);
            return main == null || main == side ? hands[0] : hands[1];
        } catch (ReflectiveOperationException absent) {
            return hands[0];
        }
    }

    // Both draws are private. An old mod widened the old names, which are gone, so the new ones are called reflectively.
    private static Method privateMethod(Class<?> type, String name, int parameters) {
        for (Class<?> owner = type; owner != null; owner = owner.getSuperclass()) {
            if (!owner.getName().equals(RENDERER)) continue;
            for (Method method : owner.getDeclaredMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == parameters) {
                    method.setAccessible(true);
                    return method;
                }
            }
        }
        throw new IllegalStateException("This Minecraft has no " + RENDERER + "." + name + " for an old mod's first-person draw");
    }

    private static void invoke(Method method, Object target, Object... arguments) {
        try {
            method.invoke(target, arguments);
        } catch (InvocationTargetException thrown) {
            Throwable cause = thrown.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        } catch (IllegalAccessException closed) {
            throw new IllegalStateException("Retromod could not call " + method + " for an old mod", closed);
        }
    }
}
