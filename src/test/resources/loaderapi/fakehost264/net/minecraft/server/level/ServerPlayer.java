package net.minecraft.server.level;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.permissions.PermissionSet;

public class ServerPlayer extends net.minecraft.world.entity.Entity {
    private final PermissionSet permissions;
    public ServerPlayer(PermissionSet permissions) { this.permissions = permissions; }
    public CommandSourceStack createCommandSourceStack() { return new CommandSourceStack(permissions, this); }
}
