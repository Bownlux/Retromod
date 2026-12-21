/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.net.shared;

/** The old networking v0 {@code PacketRegistry}, the parent of both side registries, for every mod. */
public interface LegacyPacketRegistry {

    /** Old {@code register(Identifier, PacketConsumer)}. */
    void registerLegacyV0(Object id, Object consumer);

    /** Old {@code unregister(Identifier)}. */
    void unregisterLegacyV0(Object id);

    /** Old {@code toPacket(Identifier, FriendlyByteBuf)}: the packet that carries the bytes to the other side. */
    Object toLegacyV0Packet(Object id, Object buf);
}
