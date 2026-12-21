/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.renderer;

import com.mojang.serialization.MapCodec;
import com.retromod.legacyapi.minecraft.client.renderer.LegacyItemRendererCalls;
import com.retromod.legacyapi.minecraft.client.renderer.LegacyItemRendererModel;
import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Registers {@code <namespace>:retromod_legacy_item} as an item model type for the mod constructing now. */
final class LegacyItemModelTypes {

    // NeoForge 26.1 to 26.3 add types with this event and 26.4 keeps them in a client registry. Both are looked up by
    // name, so this class links on every NeoForge 26.x host.
    private static final String MODEL_EVENT = "net.neoforged.neoforge.client.event.RegisterItemModelsEvent";
    private static final String CLIENT_REGISTRIES = "net.minecraft.client.core.registries.ClientRegistries";
    // NeoForge refuses a type id registered twice, and a mod's constructors may each run the install.
    private static final Set<String> LISTENING = ConcurrentHashMap.newKeySet();

    private LegacyItemModelTypes() {}

    /** Listens on the constructing mod's bus; NeoForge adds model types once, before the first resource reload. */
    static void listen() {
        // Construction is the only time FML names an active mod.
        ModContainer container = ModLoadingContext.get().getActiveContainer();
        IEventBus bus = container == null ? null : container.getEventBus();
        if (bus == null) return;
        String namespace = container.getNamespace();
        if (!LISTENING.add(namespace)) return;
        // This copy's item models find a stack's renderer through NeoForge's client extensions.
        LegacyItemRendererCalls.useExtensions(IClientItemExtensions::of);
        Identifier id = Identifier.fromNamespaceAndPath(namespace, LegacyItemRendererModel.TYPE_PATH);
        ResourceKey<Registry<MapCodec<? extends ItemModel.Unbaked>>> registry = clientRegistry();
        if (registry != null) {
            // The register event comes once for each registry; the type goes only into the item model one.
            bus.addListener(RegisterEvent.class, event -> {
                if (registry.equals(event.getRegistryKey())) event.register(registry, id, LegacyItemRendererModel::newType);
            });
        } else {
            listenForModelEvent(bus, id);
        }
    }

    // ClientRegistries.ITEM_MODEL_TYPE on 26.4 and newer, else null. That class holds only keys, so reading it this
    // early runs no game code.
    @SuppressWarnings("unchecked")
    private static ResourceKey<Registry<MapCodec<? extends ItemModel.Unbaked>>> clientRegistry() {
        try {
            Class<?> registries = Class.forName(CLIENT_REGISTRIES, false, LegacyItemModelTypes.class.getClassLoader());
            return (ResourceKey<Registry<MapCodec<? extends ItemModel.Unbaked>>>) registries.getField("ITEM_MODEL_TYPE").get(null);
        } catch (ReflectiveOperationException | LinkageError absent) {
            return null;
        }
    }

    // NeoForge 26.1 to 26.3 add the type when they post their item model event.
    private static void listenForModelEvent(IEventBus bus, Identifier id) {
        Class<? extends Event> type;
        Method register;
        try {
            type = Class.forName(MODEL_EVENT, false, LegacyItemModelTypes.class.getClassLoader()).asSubclass(Event.class);
            register = type.getMethod("register", Identifier.class, MapCodec.class);
        } catch (ReflectiveOperationException | ClassCastException | LinkageError absent) {
            LegacyLog.warn("Retromod left out the old item renderers of " + id.getNamespace() + ": this NeoForge has neither"
                    + " the item model registry nor the item model event. Report this line with the Retromod version.");
            return;
        }
        bus.addListener(type, event -> invokeRegister(register, event, id));
    }

    private static void invokeRegister(Method register, Event event, Identifier id) {
        try {
            register.invoke(event, id, LegacyItemRendererModel.newType());
        } catch (InvocationTargetException refused) {
            // The event's own refusal, such as a second type under one id, goes on as the event threw it.
            Throwable cause = refused.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        } catch (IllegalAccessException closed) {
            throw new IllegalStateException("Retromod could not call " + MODEL_EVENT + ".register", closed);
        }
    }
}
