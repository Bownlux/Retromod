// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.server.permissions;

public interface PermissionSet {
    PermissionSet ALL_PERMISSIONS = null;
    boolean hasPermission(Permission permission);
}
