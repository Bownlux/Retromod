/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.client.multiplayer;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.commands.suggestions.SuggestionContext;

/** 26.3's {@code ClientPacketListener.getCommands()} on 26.4, which keeps the server's command tree in a suggestion box. */
public final class LegacyClientCommands {

    private LegacyClientCommands() {}

    /** {@code listener.getCommands()}: the dispatcher the listener's suggestion box parses with. */
    public static CommandDispatcher<?> getCommands(ClientPacketListener listener) {
        // The box keeps its dispatcher to itself, but a parse result names the dispatcher that made it.
        return listener.commandSuggestions().parse("", suggestionContext(listener)).parseResults().getContext().getDispatcher();
    }

    // The call is compiled against 26.3's getter; the 26.4 redirect gives it the SuggestionContext return the host has.
    private static SuggestionContext suggestionContext(ClientPacketListener listener) {
        return (SuggestionContext) listener.getSuggestionsProvider();
    }
}
