// Compile-only stub of a 26.4.1 host type for src/legacyapi; never packaged.
package net.minecraft.network.protocol.game;

import net.minecraft.core.Holder;
import net.minecraft.world.level.gamerules.GameRule;

public record ServerboundSetGameRulePacket(java.util.List<ServerboundSetGameRulePacket.Entry> entries) {
    public record Entry(Holder<GameRule<?>> gameRule, String value) {
    }
}
