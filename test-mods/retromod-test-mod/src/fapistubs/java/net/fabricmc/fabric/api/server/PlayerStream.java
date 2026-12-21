/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.server;

import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.stream.Stream;

/** Fabric API 1.16's networking v0 player streams. A compile-time stand-in, never packaged. */
public final class PlayerStream {
    private PlayerStream() {}

    public static Stream<ServerPlayerEntity> all(MinecraftServer server) {
        throw new UnsupportedOperationException();
    }

    public static Stream<ServerPlayerEntity> world(World world) {
        throw new UnsupportedOperationException();
    }

    public static Stream<PlayerEntity> watching(Entity entity) {
        throw new UnsupportedOperationException();
    }

    public static Stream<PlayerEntity> around(World world, BlockPos pos, double radius) {
        throw new UnsupportedOperationException();
    }
}
