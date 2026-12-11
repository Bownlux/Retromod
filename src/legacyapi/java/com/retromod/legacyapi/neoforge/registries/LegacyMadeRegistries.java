/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.registries;

import com.retromod.shim.common.embedded.LegacyLog;
import java.util.function.Consumer;
import net.minecraft.core.Registry;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NewRegistryEvent;
import net.neoforged.neoforge.registries.RegistryBuilder;

/** NeoForge 26.3's {@code DeferredRegister.makeRegistry} on 26.4, which removed it along with the register's own registry. */
public final class LegacyMadeRegistries {

    private LegacyMadeRegistries() {}

    /** Builds the register's registry at once, as before, and adds it when NeoForge collects new registries. */
    public static <T> Registry<T> makeRegistry(DeferredRegister<T> register, Consumer<RegistryBuilder<T>> setup) {
        RegistryBuilder<T> builder = new RegistryBuilder<>(register.getRegistryKey());
        setup.accept(builder);
        Registry<T> registry = builder.create();
        // 26.3's register(bus) added it on the mod's bus; mods make their registries while they construct.
        ModContainer container = ModLoadingContext.get().getActiveContainer();
        IEventBus bus = container == null ? null : container.getEventBus();
        if (bus == null) {
            LegacyLog.warn("Retromod could not add the registry " + register.getRegistryKey() + " outside mod construction,"
                    + " so entries registered into it are not found. Report this line with the mod and its version.");
            return registry;
        }
        bus.addListener(NewRegistryEvent.class, event -> event.register(registry));
        return registry;
    }
}
