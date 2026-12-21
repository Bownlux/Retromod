/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.network;

import net.minecraft.network.PacketByteBuf;

/** Fabric API 1.16's networking v0 packet consumer. A compile-time stand-in, never packaged. */
@FunctionalInterface
public interface PacketConsumer {
    void accept(PacketContext context, PacketByteBuf buffer);
}
