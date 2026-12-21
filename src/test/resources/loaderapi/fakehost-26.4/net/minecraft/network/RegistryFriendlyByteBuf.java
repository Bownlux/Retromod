package net.minecraft.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.IdMapProvider;

/** The 26.4 shape: a buffer keeps holder lookups and id maps, and has no registry access getter. */
public class RegistryFriendlyByteBuf extends FriendlyByteBuf {
    private final HolderGetter.Provider registries;
    private final IdMapProvider ids;

    public RegistryFriendlyByteBuf(ByteBuf source, RegistryAccess access) {
        this(source, access, access);
    }

    public RegistryFriendlyByteBuf(ByteBuf source, HolderGetter.Provider registries, IdMapProvider ids) {
        super(source);
        this.registries = registries;
        this.ids = ids;
    }

    public HolderGetter.Provider registries() { return registries; }

    public IdMapProvider ids() { return ids; }
}
