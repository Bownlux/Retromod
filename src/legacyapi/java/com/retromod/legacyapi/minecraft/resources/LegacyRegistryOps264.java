/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.resources;

import java.lang.reflect.Field;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.RegistryOps;

/** 26.3's registry info lookup on 26.4, where RegistryOps keeps the getter provider itself; it links only on 26.4 and newer. */
public final class LegacyRegistryOps264 {

    // RegistryOps.getterProvider, which a mod's access widener opened as lookupProvider on 26.3.
    private static volatile Field getterProvider;

    private LegacyRegistryOps264() {}

    /** A read of {@code ops.lookupProvider}: the provider the ops were made with. */
    public static HolderGetter.Provider lookupProvider(RegistryOps<?> ops) {
        try {
            Field field = getterProvider;
            if (field == null) {
                field = RegistryOps.class.getDeclaredField("getterProvider");
                field.setAccessible(true);
                getterProvider = field;
            }
            return (HolderGetter.Provider) field.get(ops);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException("A mod built for 26.3 read the registry lookup of a RegistryOps, which Retromod could not "
                    + "read on 26.4. Report this with the mod and the log.", e);
        }
    }

    /** {@code new HolderLookupAdapter(provider)}: 26.4 takes the provider as it is. */
    public static HolderLookup.Provider adapter(HolderLookup.Provider provider) {
        return provider;
    }

    /** A read of {@code adapter.lookupProvider}: the adapter is the provider on 26.4. */
    public static HolderLookup.Provider adaptedProvider(HolderLookup.Provider adapter) {
        return adapter;
    }
}
