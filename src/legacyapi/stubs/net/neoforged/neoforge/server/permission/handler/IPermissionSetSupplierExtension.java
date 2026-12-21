// Compile-only stub of a NeoForge 26.4.1 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.server.permission.handler;

import net.minecraft.server.level.ServerPlayer;

public interface IPermissionSetSupplierExtension {
    default ServerPlayer player() { throw new UnsupportedOperationException(); }
}
