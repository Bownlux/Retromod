package net.minecraft.commands;

import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.permissions.PermissionSetSupplier;
import net.minecraft.world.entity.Entity;

public class CommandSourceStack implements PermissionSetSupplier {
    private final PermissionSet permissions;
    private final Entity entity;
    public CommandSourceStack(PermissionSet permissions, Entity entity) { this.permissions = permissions; this.entity = entity; }
    @Override public PermissionSet permissions() { return permissions; }
    public Entity getEntity() { return entity; }
    public boolean isPlayer() { return entity instanceof net.minecraft.server.level.ServerPlayer; }
}
