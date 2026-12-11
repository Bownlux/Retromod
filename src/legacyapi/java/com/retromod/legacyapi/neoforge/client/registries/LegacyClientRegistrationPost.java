/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.registries;

import com.retromod.shim.common.embedded.LegacyLog;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.neoforge.client.event.AppendDebugScreenProfilesEvent;
import net.neoforged.neoforge.client.registries.NeoForgeClientRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Posts this copy's old registration events while NeoForge 26.4 fills the client registries that replaced them. */
final class LegacyClientRegistrationPost {

    /** One old event and the registries its entries go into. */
    private record Kind(Supplier<LegacyRegistryEvent> factory, List<ResourceKey<?>> registries) {}

    private static final Kind DEBUG_ENTRIES = new Kind(LegacyDebugEntriesEvent::new, List.of(ClientRegistries.DEBUG_SCREEN_ENTRY));
    private static final List<Kind> KINDS = List.of(
            new Kind(LegacyParticleProvidersEvent::new, List.of(ClientRegistries.PARTICLE_PROVIDER)),
            new Kind(LegacyRenderersEvent::new, List.of(ClientRegistries.ENTITY_RENDERER, ClientRegistries.BLOCK_ENTITY_RENDERER)),
            new Kind(LegacyMenuScreensEvent::new, List.of(ClientRegistries.MENU_SCREEN)),
            new Kind(LegacyItemModelsEvent::new, List.of(ClientRegistries.ITEM_MODEL_TYPE)),
            new Kind(LegacyItemTintSourcesEvent::new, List.of(ClientRegistries.ITEM_TINT_SOURCE_TYPE)),
            new Kind(LegacyConditionalPropertiesEvent::new, List.of(ClientRegistries.CONDITIONAL_ITEM_MODEL_PROPERTY_TYPE)),
            new Kind(LegacyRangeSelectPropertiesEvent::new, List.of(ClientRegistries.RANGE_SELECT_ITEM_MODEL_PROPERTY_TYPE)),
            new Kind(LegacySelectPropertiesEvent::new, List.of(ClientRegistries.SELECT_ITEM_MODEL_PROPERTY_TYPE)),
            new Kind(LegacySpecialModelRenderersEvent::new, List.of(ClientRegistries.SPECIAL_MODEL_RENDERER_TYPE)),
            new Kind(LegacySpriteSourcesEvent::new, List.of(ClientRegistries.SPRITE_SOURCE_TYPE)),
            new Kind(LegacyModelLoadersEvent::new, List.of(NeoForgeClientRegistries.Keys.UNBAKED_MODEL_LOADER)),
            new Kind(LegacyBlockStateModelsEvent::new, List.of(NeoForgeClientRegistries.Keys.BLOCK_STATE_MODEL_TYPE,
                    NeoForgeClientRegistries.Keys.BLOCK_STATE_MODEL_DISPATCHER_TYPE)),
            new Kind(LegacyEnvironmentRenderersEvent::new, List.of(NeoForgeClientRegistries.Keys.CUSTOM_CLOUDS_RENDERER,
                    NeoForgeClientRegistries.Keys.CUSTOM_SKYBOX_RENDERER, NeoForgeClientRegistries.Keys.CUSTOM_WEATHER_EFFECT_RENDERER)),
            DEBUG_ENTRIES);

    private static boolean listening;
    // An event that fills several registries runs once, at the first of them, and each registry takes its own part.
    private static final Map<Kind, LegacyRegistryEvent> POSTED = new IdentityHashMap<>();

    private LegacyClientRegistrationPost() {}

    /** Listens on the constructing mod's bus the first time this copy installs. */
    static void listen() {
        // Construction is the only time FML names an active mod.
        ModContainer container = ModLoadingContext.get().getActiveContainer();
        IEventBus bus = container == null ? null : container.getEventBus();
        if (bus == null) return;
        synchronized (LegacyClientRegistrationPost.class) {
            if (listening) return;
            listening = true;
        }
        // NeoForge posts one register event per registry, client registries after the game's, once every mod constructed.
        bus.addListener(RegisterEvent.class, LegacyClientRegistrationPost::onRegister);
        // Debug profile additions come in their own event, after the debug entry registry is filled.
        bus.addListener(AppendDebugScreenProfilesEvent.class, LegacyClientRegistrationPost::onProfiles);
    }

    private static void onRegister(RegisterEvent event) {
        ResourceKey<?> registry = event.getRegistryKey();
        for (Kind kind : KINDS) {
            if (kind.registries().contains(registry)) posted(kind).registerInto(event);
        }
    }

    private static void onProfiles(AppendDebugScreenProfilesEvent event) {
        ((LegacyDebugEntriesEvent) posted(DEBUG_ENTRIES)).appendProfiles(event);
    }

    // The kind's event, posted the first time one of its registries fills.
    private static synchronized LegacyRegistryEvent posted(Kind kind) {
        LegacyRegistryEvent event = POSTED.get(kind);
        if (event == null) {
            event = kind.factory().get();
            POSTED.put(kind, event);
            post(event);
        }
        return event;
    }

    // Every mod's bus, one priority at a time in mod order, as NeoForge posted the old events. A library may add its
    // listener to the bus of the mod that uses it, so no bus is left out.
    private static void post(Event event) {
        List<ModContainer> mods = ModList.get().getSortedMods();
        for (EventPriority phase : EventPriority.values()) {
            for (ModContainer mod : mods) {
                IEventBus bus = mod.getEventBus();
                if (bus == null) continue;
                // This runs while the client starts, where a throw would stop the game.
                try {
                    bus.post(phase, event);
                } catch (RuntimeException | LinkageError failure) {
                    LegacyLog.warn("An old " + event.getClass().getSimpleName() + " listener on the bus of " + mod.getNamespace()
                            + " threw; Retromod went on with the next one: " + failure);
                }
            }
        }
    }
}
