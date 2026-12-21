/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.client.command.v2;

import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;

public interface ClientCommandRegistrationCallback {
    Event<ClientCommandRegistrationCallback> EVENT = EventFactory.createArrayBacked(ClientCommandRegistrationCallback.class,
            callbacks -> (dispatcher, registryAccess) -> {
                for (ClientCommandRegistrationCallback callback : callbacks) callback.register(dispatcher, registryAccess);
            });

    void register(CommandDispatcher<Object> dispatcher, Object registryAccess);
}
