/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.registries;

import com.retromod.shim.common.embedded.LegacyLog;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NewRegistryEvent;
import net.neoforged.neoforge.registries.RegistryBuilder;

/** NeoForge 26.3's {@code DeferredRegister.makeRegistry} and {@code getRegistry} on 26.4, which removed them with the register's own registry. */
public final class LegacyMadeRegistries {

    // The registries this mod made, by key; each mod carries its own copy of this class.
    private static final Map<ResourceKey<?>, Registry<?>> MADE = new ConcurrentHashMap<>();

    private LegacyMadeRegistries() {}

    /** Builds the register's registry at once, as before, and adds it when NeoForge collects new registries. */
    public static <T> Registry<T> makeRegistry(DeferredRegister<T> register, Consumer<RegistryBuilder<T>> setup) {
        RegistryBuilder<T> builder = new RegistryBuilder<>(register.getRegistryKey());
        setup.accept(builder);
        Registry<T> registry = builder.create();
        MADE.put(register.getRegistryKey(), registry);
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

    /** NeoForge 26.3's {@code DeferredRegister.getRegistry()}: a supplier that finds the register's registry when asked. */
    public static <T> Supplier<Registry<T>> getRegistry(DeferredRegister<T> register) {
        ResourceKey<? extends Registry<T>> key = register.getRegistryKey();
        return () -> registryOf(key);
    }

    @SuppressWarnings("unchecked")
    private static <T> Registry<T> registryOf(ResourceKey<? extends Registry<T>> key) {
        // A registry this mod made answers before NeoForge adds it to the root registry, as it did on 26.3.
        Registry<?> found = MADE.get(key);
        if (found == null) found = BuiltInRegistries.REGISTRY.getValue(key.identifier());
        if (found == null) {
            throw new IllegalStateException("The registry " + key.identifier() + " does not exist yet. A mod asked a"
                    + " DeferredRegister for it before registries were created; report this with the mod and its version.");
        }
        return (Registry<T>) found;
    }
}
