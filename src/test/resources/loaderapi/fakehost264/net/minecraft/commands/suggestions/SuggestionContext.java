package net.minecraft.commands.suggestions;

public interface SuggestionContext extends net.minecraft.commands.ParseContext {
    net.minecraft.world.entity.Entity entity();
    default net.minecraft.server.MinecraftServer server() { return null; }
}
