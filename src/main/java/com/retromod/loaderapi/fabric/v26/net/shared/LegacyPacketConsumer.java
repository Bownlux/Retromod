/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.net.shared;

/** The old networking v0 {@code PacketConsumer}, erased so every mod shares one type. */
@FunctionalInterface
public interface LegacyPacketConsumer {
    // Named for this type alone, so one class can implement several shared handler types.
    void acceptLegacyV0Packet(Object context, Object buf);
}
