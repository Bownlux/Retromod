/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.color;

import com.retromod.legacyapi.minecraft.client.color.ItemColors;
import com.retromod.legacyapi.minecraft.client.color.LegacyItemColorTable;
import com.retromod.legacyapi.minecraft.client.color.LegacyItemTint;
import com.retromod.legacyapi.neoforge.client.event.LegacyBlockColorsEvent;
import com.retromod.legacyapi.neoforge.client.event.LegacyItemColorsEvent;
import com.mojang.serialization.MapCodec;
import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import net.minecraft.client.color.item.ItemTintSource;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Posts this copy's old color events while NeoForge registers block tints, and adds each of its mods' item tint types. */
final class LegacyColorEventPost {

    // The mods that installed this copy, in install order. An addon that reuses its library's copy installs it too.
    private static final Set<String> NAMESPACES = new LinkedHashSet<>();
    private static final String ITEM_TINT_EVENT = "net.neoforged.neoforge.client.event.RegisterColorHandlersEvent$ItemTintSources";
    private static final String CLIENT_REGISTRIES = "net.minecraft.client.core.registries.ClientRegistries";
    private static final String ITEM_TINT_REGISTRY = "ITEM_TINT_SOURCE_TYPE";
    private static boolean listening;

    private LegacyColorEventPost() {}

    /** Notes the constructing mod, and listens on its bus the first time this copy installs. */
    static void listen() {
        // Construction is the only time FML names an active mod.
        ModContainer container = ModLoadingContext.get().getActiveContainer();
        IEventBus bus = container == null ? null : container.getEventBus();
        if (bus == null) return;
        synchronized (NAMESPACES) {
            NAMESPACES.add(container.getNamespace());
            if (listening) return;
            listening = true;
        }
        // NeoForge 26.1 to 26.3 post an item tint event in Minecraft's constructor, after every mod constructed and
        // before the first resource reload reads the item definitions that name these types. 26.4 fills a client
        // registry at that point instead. Both are reached by name, so this class links on every NeoForge 26.x host.
        ResourceKey<Registry<MapCodec<? extends ItemTintSource>>> registry = itemTintRegistry();
        if (registry != null) {
            bus.addListener(RegisterEvent.class, event -> {
                if (registry.equals(event.getRegistryKey())) addTintTypes((id, type) -> event.register(registry, id, () -> type));
            });
        } else {
            listenForTintEvent(bus);
        }
        // NeoForge posts a mod-bus event one priority at a time across every mod. Every copy posts its old block event
        // at NORMAL and its old item event at LOWEST, so every old block handler runs before the first old item
        // handler, as NeoForge 1.21.1 posted the item event after the block event.
        bus.addListener(EventPriority.NORMAL, RegisterColorHandlersEvent.BlockTintSources.class,
                event -> post(new LegacyBlockColorsEvent(event.getBlockColors())));
        bus.addListener(EventPriority.LOWEST, RegisterColorHandlersEvent.BlockTintSources.class,
                event -> post(new LegacyItemColorsEvent(ItemColors.shared(), event.getBlockColors())));
    }

    // Every mod's bus, one priority at a time in mod order, as NeoForge posts a mod-bus event. A library such as
    // Zeta may add its listener to the bus of the mod that uses it, so no bus is left out.
    private static void post(Event event) {
        List<ModContainer> mods = ModList.get().getSortedMods();
        for (EventPriority phase : EventPriority.values()) {
            for (ModContainer mod : mods) {
                IEventBus bus = mod.getEventBus();
                if (bus == null) continue;
                // This runs while Minecraft starts, where a throw would stop the game.
                try {
                    bus.post(phase, event);
                } catch (RuntimeException | LinkageError failure) {
                    LegacyLog.warn("An old color listener on the bus of " + mod.getNamespace() + " threw; Retromod went on"
                            + " with the next one: " + failure);
                }
            }
        }
    }

    // ClientRegistries.ITEM_TINT_SOURCE_TYPE on 26.4 and newer, else null. That class holds only keys, so reading it
    // this early runs no game code.
    @SuppressWarnings("unchecked")
    private static ResourceKey<Registry<MapCodec<? extends ItemTintSource>>> itemTintRegistry() {
        try {
            Class<?> registries = Class.forName(CLIENT_REGISTRIES, false, LegacyColorEventPost.class.getClassLoader());
            return (ResourceKey<Registry<MapCodec<? extends ItemTintSource>>>) registries.getField(ITEM_TINT_REGISTRY).get(null);
        } catch (ReflectiveOperationException | LinkageError absent) {
            return null;
        }
    }

    // NeoForge 26.1 to 26.3 add item tint types through their item tint event.
    private static void listenForTintEvent(IEventBus bus) {
        Class<? extends Event> type;
        Method register;
        try {
            type = Class.forName(ITEM_TINT_EVENT, false, LegacyColorEventPost.class.getClassLoader()).asSubclass(Event.class);
            register = type.getMethod("register", Identifier.class, MapCodec.class);
        } catch (ReflectiveOperationException | ClassCastException | LinkageError absent) {
            LegacyLog.warn("Retromod could not add the old item tint types: this NeoForge has neither the item tint type"
                    + " registry nor the item tint event. Report this line with the Retromod version.");
            return;
        }
        bus.addListener(type, event -> addTintTypes((id, codec) -> invokeRegister(register, event, id, codec)));
    }

    private static void invokeRegister(Method register, Event event, Identifier id, MapCodec<?> codec) {
        try {
            register.invoke(event, id, codec);
        } catch (InvocationTargetException refused) {
            // The event's own refusal, such as a second type under one id, goes on as the event threw it.
            Throwable cause = refused.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        } catch (IllegalAccessException closed) {
            throw new IllegalStateException("Retromod could not call " + ITEM_TINT_EVENT + ".register", closed);
        }
    }

    /** Adds {@code <namespace>:retromod_legacy_color} for each mod that installed this copy. */
    private static void addTintTypes(BiConsumer<Identifier, MapCodec<? extends ItemTintSource>> register) {
        for (String namespace : namespaces()) {
            try {
                // NeoForge maps a codec to one id, so each namespace gets its own.
                register.accept(Identifier.fromNamespaceAndPath(namespace, LegacyItemColorTable.TINT_TYPE), LegacyItemTint.newType());
            } catch (RuntimeException | LinkageError failure) {
                LegacyLog.warn("Retromod could not add the item tint type " + namespace + ":" + LegacyItemColorTable.TINT_TYPE
                        + " (" + failure + "), so the item definitions of " + namespace + " that name it show the missing model");
            }
        }
    }

    private static List<String> namespaces() {
        synchronized (NAMESPACES) {
            return new ArrayList<>(NAMESPACES);
        }
    }
}
