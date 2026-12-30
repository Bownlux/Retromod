/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.oldshape.v26_1;

import java.util.Locale;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.world.scores.Team;
import net.minecraft.world.scores.TeamColor;

/** 26.1 chat and formatting calls on 26.4. */
public final class ChatCalls {

    private ChatCalls() {}

    /** {@code ChatFormatting.getSerializedName()}: 26.1 used the lower-case constant name, such as {@code dark_red}. */
    public static String getSerializedName(ChatFormatting formatting) {
        return formatting.name().toLowerCase(Locale.ROOT);
    }

    /** {@code ChatFormatting.getName()}: the same lower-case name. */
    public static String getName(ChatFormatting formatting) {
        return formatting.name().toLowerCase(Locale.ROOT);
    }

    /** {@code ChatFormatting.getByName(String)}. */
    public static ChatFormatting getByName(String name) {
        if (name == null) return null;
        // 26.1 compared names by their letters alone, ignoring case, so dark_red, darkred and Dark Red all match.
        String wanted = lettersOf(name);
        for (ChatFormatting formatting : ChatFormatting.values()) {
            if (lettersOf(formatting.name()).equals(wanted)) return formatting;
        }
        return null;
    }

    private static String lettersOf(String name) {
        StringBuilder letters = new StringBuilder(name.length());
        for (char c : name.toLowerCase(Locale.ROOT).toCharArray()) {
            if (c >= 'a' && c <= 'z') letters.append(c);
        }
        return letters.toString();
    }

    /** {@code Team.getColor()} as a formatting. */
    public static ChatFormatting getColor(Team team) {
        // 26.4 answers its own color enum, named like the formattings, and an empty value where 26.1 answered RESET.
        Optional<TeamColor> color = team.getColor();
        if (color.isEmpty()) return ChatFormatting.RESET;
        String name = color.get().getSerializedName().toUpperCase(Locale.ROOT);
        for (ChatFormatting formatting : ChatFormatting.values()) {
            if (formatting.name().equals(name)) return formatting;
        }
        return ChatFormatting.RESET;
    }

    /** {@code ClientboundPlayerChatPacket.unsignedContent()}: 26.1 kept a nullable component where 26.4 keeps an optional one. */
    public static Component unsignedContent(ClientboundPlayerChatPacket packet) {
        return packet.unsignedContent().orElse(null);
    }
}
