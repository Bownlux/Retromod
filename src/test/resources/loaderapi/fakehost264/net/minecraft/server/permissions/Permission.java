package net.minecraft.server.permissions;

public interface Permission {
    record HasCommandLevel(PermissionLevel level) implements Permission {}
}
