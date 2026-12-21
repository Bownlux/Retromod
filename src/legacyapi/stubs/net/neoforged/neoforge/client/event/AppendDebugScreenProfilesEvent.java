// Compile-only stub of a NeoForge 26.4 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.client.event;

import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.components.debug.DebugScreenProfile;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.Event;

// A mod-bus event on the host.
public final class AppendDebugScreenProfilesEvent extends Event {
    public void includeInProfile(ResourceKey<DebugScreenEntry> entry, DebugScreenProfile profile, DebugScreenEntryStatus status) {
        throw new UnsupportedOperationException();
    }
}
