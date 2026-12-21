/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.client.command.v1;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.command.CommandSource;
import net.minecraft.text.Text;

/** Fabric API 1.17's client command source. A compile-time stand-in, never packaged. */
public interface FabricClientCommandSource extends CommandSource {
    void sendFeedback(Text message);

    MinecraftClient getClient();

    ClientWorld getWorld();
}
