// Compile-only stub of a NeoForge 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.registries;

import net.minecraft.core.Registry;
import net.neoforged.bus.api.Event;

public class NewRegistryEvent extends Event {
    public <T> void register(Registry<T> registry) { throw new UnsupportedOperationException(); }
}
