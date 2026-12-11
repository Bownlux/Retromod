/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.client.rendering;

import java.lang.reflect.Field;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;

/** Fabric API's 1.20 to 1.21.1 cape callback, served by 26.x's, which passes the player's render state instead of the player. */
public final class LegacyCapeRender {

    // The state's entity id, read by reflection so a host without the field allows every cape instead of failing.
    private static final Field ID = idField();

    private LegacyCapeRender() {}

    /** An old cape callback, whose host method finds the player the state was extracted from. */
    @FunctionalInterface
    public interface AllowCapeRender extends LivingEntityFeatureRenderEvents.AllowCapeRender {

        boolean allowCapeRender(AbstractClientPlayer player);

        @Override
        default boolean allowCapeRender(AvatarRenderState state) {
            AbstractClientPlayer player = player(state);
            return player == null || allowCapeRender(player);
        }
    }

    /** An old callback lambda, typed as the host callback the mod's code names. */
    public static LivingEntityFeatureRenderEvents.AllowCapeRender wrap(AllowCapeRender callback) {
        return callback;
    }

    /** {@code callback.allowCapeRender(player)}: an old callback's own answer; a 26.x callback needs a render state, so it allows. */
    public static boolean allowCapeRender(LivingEntityFeatureRenderEvents.AllowCapeRender callback, AbstractClientPlayer player) {
        return !(callback instanceof AllowCapeRender old) || old.allowCapeRender(player);
    }

    // The player behind a render state, by its entity id in the client's level; null when it cannot be found.
    static AbstractClientPlayer player(AvatarRenderState state) {
        ClientLevel level = Minecraft.getInstance().level;
        if (state == null || level == null || ID == null) return null;
        try {
            return level.getEntity(ID.getInt(state)) instanceof AbstractClientPlayer player ? player : null;
        } catch (IllegalAccessException | RuntimeException failure) {
            return null;
        }
    }

    private static Field idField() {
        try {
            return AvatarRenderState.class.getField("id");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError absent) {
            return null;
        }
    }
}
