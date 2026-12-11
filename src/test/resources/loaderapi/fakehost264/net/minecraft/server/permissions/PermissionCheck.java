package net.minecraft.server.permissions;

public interface PermissionCheck {
    boolean check(PermissionSet permissions);
    com.mojang.serialization.MapCodec<? extends PermissionCheck> codec();
}
