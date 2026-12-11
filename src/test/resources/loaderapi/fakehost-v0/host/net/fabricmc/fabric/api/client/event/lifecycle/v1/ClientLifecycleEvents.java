/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.client.event.lifecycle.v1;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;

public final class ClientLifecycleEvents {
    public static final Event<ClientStarted> CLIENT_STARTED = EventFactory.createArrayBacked(ClientStarted.class,
            callbacks -> client -> {
                for (ClientStarted callback : callbacks) callback.onClientStarted(client);
            });

    private ClientLifecycleEvents() {}

    public interface ClientStarted {
        void onClientStarted(Object client);
    }
}
