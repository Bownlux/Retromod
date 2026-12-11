/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.net.shared;

import com.retromod.loaderapi.fabric.v26.net.LegacyV0Networking;

/** The old networking v0 {@code ClientSidePacketRegistry}, served by the raw play channels of batch N1. */
public interface LegacyClientSidePacketRegistry extends LegacyPacketRegistry {

    /** The old {@code INSTANCE}. */
    LegacyClientSidePacketRegistry INSTANCE = new LegacyClientSidePacketRegistry() { };

    // Default methods, so a mod class that implemented the old interface still loads. Every
    // overload has its own name, because several erase to the same descriptor.

    @Override
    default void registerLegacyV0(Object id, Object consumer) {
        LegacyV0Networking.clientRegister(id, consumer);
    }

    @Override
    default void unregisterLegacyV0(Object id) {
        LegacyV0Networking.clientUnregister(id);
    }

    @Override
    default Object toLegacyV0Packet(Object id, Object buf) {
        return LegacyV0Networking.clientPacket(id, buf);
    }

    /** Old {@code canServerReceive(Identifier)}. */
    default boolean canServerReceiveLegacyV0(Object id) {
        return LegacyV0Networking.clientCanSend(id);
    }

    /** Old {@code sendToServer(Identifier, FriendlyByteBuf)}. */
    default void sendLegacyV0ToServer(Object id, Object buf) {
        LegacyV0Networking.clientSend(id, buf, null);
    }

    /** Old {@code sendToServer(Identifier, FriendlyByteBuf, GenericFutureListener)}. */
    default void sendLegacyV0ToServerWithListener(Object id, Object buf, Object listener) {
        LegacyV0Networking.clientSend(id, buf, listener);
    }

    /** Old {@code sendToServer(Packet)}. */
    default void sendLegacyV0PacketToServer(Object packet) {
        LegacyV0Networking.clientSendPacket(packet, null);
    }

    /** Old {@code sendToServer(Packet, GenericFutureListener)}. */
    default void sendLegacyV0PacketToServerWithListener(Object packet, Object listener) {
        LegacyV0Networking.clientSendPacket(packet, listener);
    }
}
