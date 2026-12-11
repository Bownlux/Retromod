// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.transfer.v1.storage.base;

import net.fabricmc.fabric.api.transfer.v1.storage.TransferVariant;

public abstract class SingleVariantStorage<T extends TransferVariant<?>> {
    public T variant;
    public long amount;
}
