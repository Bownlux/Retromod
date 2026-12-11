/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import com.mojang.serialization.MapCodec;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionSet;

import java.util.function.Predicate;

/** An old command requirement that read only the source's permissions, as the permission check 26.4 requires. */
@SuppressWarnings({"rawtypes", "unchecked"})
final class LegacyPermissionCheck implements PermissionCheck {

    private final Predicate onPermissions;

    LegacyPermissionCheck(Predicate onPermissions) {
        this.onPermissions = onPermissions;
    }

    @Override
    public boolean check(PermissionSet permissions) {
        return onPermissions.test(permissions);
    }

    @Override
    public MapCodec<? extends PermissionCheck> codec() {
        return LegacyNoDataCodec.instance();
    }
}
