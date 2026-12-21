// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.commands.suggestions;

public interface SuggestionContext extends net.minecraft.commands.ParseContext {
    net.minecraft.core.HolderLookup.Provider holderLookups();
    net.minecraft.world.level.Level level();
    net.minecraft.server.MinecraftServer server();
}
