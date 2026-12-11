// Compile-only stub of a 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.server.permissions;

public interface PermissionCheck {
    boolean check(PermissionSet permissions);
    com.mojang.serialization.MapCodec<? extends PermissionCheck> codec();
}
