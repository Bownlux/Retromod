/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.server.permission;

import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionSetSupplier;
import net.neoforged.neoforge.server.permission.handler.IPermissionSetSupplierExtension;
import net.neoforged.neoforge.server.permission.nodes.PermissionDynamicContext;
import net.neoforged.neoforge.server.permission.nodes.PermissionNode;

/** NeoForge 26.4 permission resolvers, which take the player, on NeoForge 26.4.1, which hands them a permission set supplier. */
public final class LegacyPermissionResolvers {

    private LegacyPermissionResolvers() {}

    /** The resolver shape an old mod's lambda is built as. */
    @FunctionalInterface
    public interface PlayerResolver<T> {
        T resolve(ServerPlayer player, UUID playerUUID, PermissionDynamicContext<?>... context);
    }

    /** An old resolver as the resolver 26.4.1 asks. */
    public static <T> PermissionNode.PermissionResolver<T> resolver(PlayerResolver<T> old) {
        return (supplier, playerUUID, context) -> old.resolve(playerOf(supplier), playerUUID, context);
    }

    /** The player behind a supplier, as 26.4.1's own handler reads it: null for the console, a command block or an offline check. */
    public static ServerPlayer playerOf(PermissionSetSupplier supplier) {
        return supplier == null ? null : ((IPermissionSetSupplierExtension) supplier).player();
    }
}
