package net.minecraft.server.permissions;

// A source's command level, answering level checks at or below it.
public record LevelBasedPermissionSet(PermissionLevel level) implements PermissionSet {
    @Override
    public boolean hasPermission(Permission permission) {
        return permission instanceof Permission.HasCommandLevel needed && needed.level().id() <= level.id();
    }
}
