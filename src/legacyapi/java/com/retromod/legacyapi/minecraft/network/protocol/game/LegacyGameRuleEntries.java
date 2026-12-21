/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.network.protocol.game;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundSetGameRulePacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.gamerules.GameRule;

/** The game rule packet entry's registry key form, which 26.4.1 replaced with the rule's registry holder. */
public final class LegacyGameRuleEntries {

    private LegacyGameRuleEntries() {}

    /** The entry 26.4.1 builds for the same rule: the game rule registry's own holder for the key. */
    public static ServerboundSetGameRulePacket.Entry entry(ResourceKey<GameRule<?>> key, String value) {
        // 26.4.1 writes the rule by its registry id, so a key the registry lacks has no form the packet can send.
        Holder<GameRule<?>> rule = BuiltInRegistries.GAME_RULE.get(key).orElseThrow(() -> new IllegalArgumentException(
                "Minecraft 26.4.1 sends a game rule by its registry entry, and " + key
                        + " is not a registered game rule"));
        return new ServerboundSetGameRulePacket.Entry(rule, value);
    }

    /** The registry key of the entry's rule, as 26.4 and older returned it. */
    public static ResourceKey<GameRule<?>> gameRuleKey(ServerboundSetGameRulePacket.Entry entry) {
        // Entries the game builds or receives hold registry references, which always carry their key.
        return entry.gameRule().unwrapKey().orElseThrow(() -> new IllegalStateException(
                "This game rule entry holds a rule that is not in the game rule registry, so it has no key"));
    }
}
