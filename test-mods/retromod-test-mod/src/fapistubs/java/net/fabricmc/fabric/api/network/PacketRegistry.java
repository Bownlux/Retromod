/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.Packet;
import net.minecraft.util.Identifier;

/** Fabric API 1.16's networking v0 packet registry. A compile-time stand-in, never packaged. */
public interface PacketRegistry {
    Packet<?> toPacket(Identifier id, PacketByteBuf buf);

    void register(Identifier id, PacketConsumer consumer);

    void unregister(Identifier id);
}
