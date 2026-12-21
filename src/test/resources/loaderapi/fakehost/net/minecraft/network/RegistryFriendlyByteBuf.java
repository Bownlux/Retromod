package net.minecraft.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.RegistryAccess;

/** The 26.1 to 26.3 shape: a buffer that keeps the registry access it was read with. */
public class RegistryFriendlyByteBuf extends FriendlyByteBuf {
    private final RegistryAccess access;

    public RegistryFriendlyByteBuf(ByteBuf source, RegistryAccess access) {
        super(source);
        this.access = access;
    }

    public RegistryAccess registryAccess() { return access; }
}
