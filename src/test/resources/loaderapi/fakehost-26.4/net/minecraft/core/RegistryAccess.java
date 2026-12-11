package net.minecraft.core;

import net.minecraft.core.registries.IdMapProvider;

/** The 26.4 shape: a registry access is the holder lookups and id maps a 26.4 buffer keeps. */
public interface RegistryAccess extends HolderGetter.Provider, IdMapProvider {
    RegistryAccess EMPTY = new RegistryAccess() {};
}
