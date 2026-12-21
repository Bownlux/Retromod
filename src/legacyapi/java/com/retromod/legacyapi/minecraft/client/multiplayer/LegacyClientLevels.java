/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.multiplayer;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.Field;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.LevelHeightAccessor;

/** 26.3's client level constructor and horizon height on 26.4, which dropped the debug flag, the seed and the horizon. */
public final class LegacyClientLevels {

    private static volatile Field flat;

    private LegacyClientLevels() {}

    /** {@code new ClientLevel(...)} in 26.3's form: 26.4 no longer takes the debug world flag or the biome zoom seed. */
    public static ClientLevel clientLevel(ClientPacketListener connection, ClientLevel.ClientLevelData data, ResourceKey<?> dimension,
            Holder<?> type, int viewDistance, int simulationDistance, LevelExtractor extractor, boolean debug, long biomeZoomSeed,
            int seaLevel) {
        return new ClientLevel(connection, data, dimension, type, viewDistance, simulationDistance, extractor, seaLevel);
    }

    /** {@code data.getHorizonHeight(level)}: a flat world's horizon is its floor, any other world's is sea height. */
    public static double getHorizonHeight(ClientLevel.ClientLevelData data, LevelHeightAccessor level) {
        return isFlat(data) ? level.getMinY() : 63.0;
    }

    // The flag is private; 26.4 keeps it for the void fog and no longer answers the horizon from it.
    private static boolean isFlat(ClientLevel.ClientLevelData data) {
        try {
            Field field = flat;
            if (field == null) {
                field = ClientLevel.ClientLevelData.class.getDeclaredField("isFlat");
                field.setAccessible(true);
                flat = field;
            }
            return field.getBoolean(data);
        } catch (ReflectiveOperationException | RuntimeException unreachable) {
            LegacyLog.warnOnce("client level flat", "Retromod could not read whether the client world is flat, so an old "
                    + "mod's sky uses sea height: " + unreachable);
            return false;
        }
    }
}
