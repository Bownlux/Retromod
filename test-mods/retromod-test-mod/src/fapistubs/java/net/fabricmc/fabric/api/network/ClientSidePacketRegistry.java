/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/** Fabric API 1.16's networking v0 client registry. A compile-time stand-in, never packaged. */
public interface ClientSidePacketRegistry extends PacketRegistry {
    ClientSidePacketRegistry INSTANCE = null;

    boolean canServerReceive(Identifier id);

    void sendToServer(Identifier id, PacketByteBuf buf);
}
