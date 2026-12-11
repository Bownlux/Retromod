/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.client.registries;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.components.debug.DebugScreenProfile;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.neoforge.client.event.AppendDebugScreenProfilesEvent;

/** NeoForge 26.3's {@code RegisterDebugEntriesEvent}: entries go into 26.4's debug entry registry, profiles into its profile event. */
public class LegacyDebugEntriesEvent extends LegacyRegistryEvent {

    private record Include(Identifier id, DebugScreenProfile profile, DebugScreenEntryStatus status) {}

    private final List<Include> includes = new ArrayList<>();

    LegacyDebugEntriesEvent() {}

    /** {@code register(id, entry)}. */
    public void register(Identifier id, DebugScreenEntry entry) {
        add(ClientRegistries.DEBUG_SCREEN_ENTRY, id, entry);
    }

    /** {@code isRegistered(id)}: an entry the game already has, or one an old listener added. */
    public boolean isRegistered(Identifier id) {
        return queued(ClientRegistries.DEBUG_SCREEN_ENTRY, id) || BuiltInClientRegistries.DEBUG_SCREEN_ENTRY.containsKey(id);
    }

    /** {@code includeInProfile(id, profile, status)}: applied when NeoForge 26.4 asks for profile additions. */
    public void includeInProfile(Identifier id, DebugScreenProfile profile, DebugScreenEntryStatus status) {
        synchronized (includes) {
            includes.add(new Include(id, profile, status));
        }
    }

    /** {@code isIncludedInProfile(id, profile)}: whether an old listener put the entry in the profile. */
    public boolean isIncludedInProfile(Identifier id, DebugScreenProfile profile) {
        synchronized (includes) {
            return includes.stream().anyMatch(include -> include.id().equals(id) && include.profile() == profile);
        }
    }

    /** Adds the profile entries the old listeners asked for; 26.4 checks them against the filled entry registry. */
    void appendProfiles(AppendDebugScreenProfilesEvent event) {
        List<Include> taken;
        synchronized (includes) {
            taken = new ArrayList<>(includes);
            includes.clear();
        }
        for (Include include : taken) {
            event.includeInProfile(ResourceKey.create(ClientRegistries.DEBUG_SCREEN_ENTRY, include.id()), include.profile(),
                    include.status());
        }
    }
}
