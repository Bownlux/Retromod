/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.network;

import net.fabricmc.api.EnvType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.thread.ThreadExecutor;

/** Fabric API 1.16's networking v0 packet context. A compile-time stand-in, never packaged. */
public interface PacketContext {
    EnvType getPacketEnvironment();

    PlayerEntity getPlayer();

    ThreadExecutor<?> getTaskQueue();
}
