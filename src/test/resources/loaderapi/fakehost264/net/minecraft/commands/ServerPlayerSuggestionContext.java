package net.minecraft.commands;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionSet;

public class ServerPlayerSuggestionContext implements net.minecraft.commands.suggestions.SuggestionContext {
    private final ServerPlayer player;
    private final PermissionSet permissions;
    public ServerPlayerSuggestionContext(ServerPlayer player, PermissionSet permissions) { this.player = player; this.permissions = permissions; }
    @Override public PermissionSet permissions() { return permissions; }
    @Override public net.minecraft.world.entity.Entity entity() { return player; }
    @Override public net.minecraft.server.MinecraftServer server() { return SERVER; }
    private static final net.minecraft.server.MinecraftServer SERVER = new net.minecraft.server.MinecraftServer();
}
