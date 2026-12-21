/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.fabricmc.fabric.api.command.v2;

import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.commands.Commands;

public interface CommandRegistrationCallback {
    Event<CommandRegistrationCallback> EVENT = EventFactory.createArrayBacked(CommandRegistrationCallback.class,
            callbacks -> (dispatcher, registryAccess, environment) -> {
                for (CommandRegistrationCallback callback : callbacks) callback.register(dispatcher, registryAccess, environment);
            });

    void register(CommandDispatcher<Object> dispatcher, Object registryAccess, Commands.CommandSelection environment);
}
