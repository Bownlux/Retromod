/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.net.shared;

import com.retromod.loaderapi.fabric.v26.net.LegacyV0Networking;

/** The old networking v0 {@code ServerSidePacketRegistry}, served by the raw play channels of batch N1. */
public interface LegacyServerSidePacketRegistry extends LegacyPacketRegistry {

    /** The old {@code INSTANCE}. */
    LegacyServerSidePacketRegistry INSTANCE = new LegacyServerSidePacketRegistry() { };

    // Default methods, so a mod class that implemented the old interface still loads. Every
    // overload has its own name, because several erase to the same descriptor.

    @Override
    default void registerLegacyV0(Object id, Object consumer) {
        LegacyV0Networking.serverRegister(id, consumer);
    }

    @Override
    default void unregisterLegacyV0(Object id) {
        LegacyV0Networking.serverUnregister(id);
    }

    @Override
    default Object toLegacyV0Packet(Object id, Object buf) {
        return LegacyV0Networking.serverPacket(id, buf);
    }

    /** Old {@code canPlayerReceive(Player, Identifier)}. */
    default boolean canPlayerReceiveLegacyV0(Object player, Object id) {
        return LegacyV0Networking.serverCanSend(player, id);
    }

    /** Old {@code sendToPlayer(Player, Identifier, FriendlyByteBuf)}. */
    default void sendLegacyV0ToPlayer(Object player, Object id, Object buf) {
        LegacyV0Networking.serverSend(player, id, buf, null);
    }

    /** Old {@code sendToPlayer(Player, Identifier, FriendlyByteBuf, GenericFutureListener)}. */
    default void sendLegacyV0ToPlayerWithListener(Object player, Object id, Object buf, Object listener) {
        LegacyV0Networking.serverSend(player, id, buf, listener);
    }

    /** Old {@code sendToPlayer(Player, Packet)}. */
    default void sendLegacyV0PacketToPlayer(Object player, Object packet) {
        LegacyV0Networking.serverSendPacket(player, packet, null);
    }

    /** Old {@code sendToPlayer(Player, Packet, GenericFutureListener)}. */
    default void sendLegacyV0PacketToPlayerWithListener(Object player, Object packet, Object listener) {
        LegacyV0Networking.serverSendPacket(player, packet, listener);
    }
}
