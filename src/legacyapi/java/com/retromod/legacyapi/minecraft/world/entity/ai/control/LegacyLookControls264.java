/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.entity.ai.control;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.LookControl;
import net.minecraft.world.entity.ai.control.StandardLookControl;

/** 26.3's look control calls on 26.4, where LookControl is an interface and its old class is StandardLookControl; it links only on 26.4 and newer. */
public final class LegacyLookControls264 {

    private LegacyLookControls264() {}

    /** {@code new LookControl(mob)}: the same control, under its 26.4 name. */
    public static LookControl create(Mob mob) {
        return new StandardLookControl(mob);
    }

    /** {@code control.getWantedX()}, read from the wanted position 26.4 keeps. */
    public static double getWantedX(LookControl control) {
        return control.getWantedPosition().x;
    }

    public static double getWantedY(LookControl control) {
        return control.getWantedPosition().y;
    }

    public static double getWantedZ(LookControl control) {
        return control.getWantedPosition().z;
    }
}
