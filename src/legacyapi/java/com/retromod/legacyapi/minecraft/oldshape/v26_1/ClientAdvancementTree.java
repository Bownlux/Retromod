/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.oldshape.v26_1;

import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

/** Reads the client's advancement tree, in a class of its own so a dedicated server never links a client class. */
final class ClientAdvancementTree {

    private ClientAdvancementTree() {}

    /** The client tree's node for {@code display}, or null on a server or with no connection. */
    static AdvancementNode find(DisplayInfo display) {
        try {
            ClientPacketListener connection = Minecraft.getInstance().getConnection();
            return connection == null ? null : AdvancementCalls.find(connection.getAdvancements().tree().nodes(), display);
        } catch (LinkageError noClient) {
            return null;
        }
    }
}
