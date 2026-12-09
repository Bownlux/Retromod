/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.event;

import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.RegisterEvent;

/** A debug screen entry per old mod that posts this copy's old debug text event and shows its two columns. */
final class LegacyDebugTextEntry implements DebugScreenEntry {

    // NeoForge 26.1 to 26.3 collect entries with this event and 26.4 keeps them in a client registry. Both are
    // looked up by name, so this class links on every NeoForge 26.x host.
    private static final String ENTRY_EVENT = "net.neoforged.neoforge.client.event.RegisterDebugEntriesEvent";
    private static final String CLIENT_REGISTRIES = "net.minecraft.client.core.registries.ClientRegistries";
    private static boolean listening;

    private final Identifier left;
    private final Identifier right;
    private volatile boolean failed;

    private LegacyDebugTextEntry(String modId) {
        this.left = Identifier.fromNamespaceAndPath("retromod", "legacy_debug_text/" + modId + "/left");
        this.right = Identifier.fromNamespaceAndPath("retromod", "legacy_debug_text/" + modId + "/right");
    }

    /** Registers this copy's entry on the constructing mod's bus, once; the player turns it on in the debug options. */
    static void listen() {
        // Construction is the only time FML names an active mod.
        ModContainer container = ModLoadingContext.get().getActiveContainer();
        IEventBus bus = container == null ? null : container.getEventBus();
        if (bus == null) return;
        synchronized (LegacyDebugTextEntry.class) {
            if (listening) return;
            listening = true;
        }
        String modId = container.getModId();
        Identifier id = Identifier.fromNamespaceAndPath("retromod", "legacy_debug_text/" + modId);
        LegacyDebugTextEntry entry = new LegacyDebugTextEntry(modId);
        ResourceKey<Registry<DebugScreenEntry>> registry = clientRegistry();
        if (registry != null) {
            // The register event comes once for each registry and adds the entry only to its own.
            bus.addListener(RegisterEvent.class, event -> event.register(registry, id, () -> entry));
        } else {
            listenForEntryEvent(bus, id, entry);
        }
    }

    // ClientRegistries.DEBUG_SCREEN_ENTRY on 26.4 and newer, else null. That class holds only keys, so
    // reading it this early runs no game code.
    @SuppressWarnings("unchecked")
    private static ResourceKey<Registry<DebugScreenEntry>> clientRegistry() {
        try {
            Class<?> registries = Class.forName(CLIENT_REGISTRIES, false, LegacyDebugTextEntry.class.getClassLoader());
            return (ResourceKey<Registry<DebugScreenEntry>>) registries.getField("DEBUG_SCREEN_ENTRY").get(null);
        } catch (ReflectiveOperationException | LinkageError absent) {
            return null;
        }
    }

    // NeoForge 26.1 to 26.3 register the entry when they post the old registration event.
    private static void listenForEntryEvent(IEventBus bus, Identifier id, DebugScreenEntry entry) {
        Class<? extends Event> type;
        Method register;
        try {
            type = Class.forName(ENTRY_EVENT, false, LegacyDebugTextEntry.class.getClassLoader()).asSubclass(Event.class);
            register = type.getMethod("register", Identifier.class, DebugScreenEntry.class);
        } catch (ReflectiveOperationException | ClassCastException | LinkageError absent) {
            LegacyLog.warn("Retromod left out the old debug screen text " + id + ": this NeoForge has neither the debug "
                    + "entry registry nor the old registration event. Report this line with the Retromod version.");
            return;
        }
        bus.addListener(type, event -> invokeRegister(register, event, id, entry));
    }

    private static void invokeRegister(Method register, Event event, Identifier id, DebugScreenEntry entry) {
        try {
            register.invoke(event, id, entry);
        } catch (InvocationTargetException refused) {
            // The event's own refusal, such as a second entry under one id, goes on as the event threw it.
            Throwable cause = refused.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException(cause);
        } catch (IllegalAccessException closed) {
            throw new IllegalStateException("Retromod could not call " + ENTRY_EVENT + ".register", closed);
        }
    }

    @Override
    public void display(DebugScreenDisplayer displayer, Level level, LevelChunk clientChunk, LevelChunk serverChunk) {
        // After one failure the event is not posted again, since a broken listener would fail on every frame.
        if (failed) return;
        LegacyDebugTextEvent event = new LegacyDebugTextEvent();
        try {
            NeoForge.EVENT_BUS.post(event);
        } catch (RuntimeException | LinkageError failure) {
            failed = true;
            LegacyLog.warnOnce("debug text " + left, "An old debug screen text listener failed, so its mod's debug text is "
                    + "left out until the game restarts: " + failure);
            return;
        }
        if (!event.getLeft().isEmpty()) displayer.addToGroup(left, event.getLeft());
        if (!event.getRight().isEmpty()) displayer.addToGroup(right, event.getRight());
    }
}
