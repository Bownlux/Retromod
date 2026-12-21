/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.network;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.Packet;
import net.minecraft.util.Identifier;

/** Fabric API 1.16's networking v0 server registry. A compile-time stand-in, never packaged. */
public interface ServerSidePacketRegistry extends PacketRegistry {
    ServerSidePacketRegistry INSTANCE = null;

    boolean canPlayerReceive(PlayerEntity player, Identifier id);

    void sendToPlayer(PlayerEntity player, Packet<?> packet);

    void sendToPlayer(PlayerEntity player, Identifier id, PacketByteBuf buf);
}
