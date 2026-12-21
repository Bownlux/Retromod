// Compile-only stub of a NeoForge 26.4.1 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.server.permission.nodes;

import java.util.UUID;
import net.minecraft.server.permissions.PermissionSetSupplier;

public final class PermissionNode<T> {
    private PermissionNode() {}

    // 26.4.1 shape: the resolver asks a permission set supplier, which may be a player or a command source.
    @FunctionalInterface
    public interface PermissionResolver<T> {
        T resolve(PermissionSetSupplier supplier, UUID playerUUID, PermissionDynamicContext<?>... context);
    }
}
