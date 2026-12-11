/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.net.shared;

/** The old networking v0 {@code PacketContext} a consumer receives, erased so every mod shares one type. */
public interface LegacyPacketContext {

    /** Old {@code getPacketEnvironment()}: Fabric Loader's {@code EnvType} of the receiving side. */
    Object legacyV0Environment();

    /** Old {@code getPlayer()}: the sending player on a server, the client's own player on a client. */
    Object legacyV0Player();

    /** Old {@code getTaskQueue()}: the server or client, which runs tasks on its game thread. */
    Object legacyV0TaskQueue();
}
