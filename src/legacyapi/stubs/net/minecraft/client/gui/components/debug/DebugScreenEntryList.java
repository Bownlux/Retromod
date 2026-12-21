// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.components.debug;

import net.minecraft.resources.Identifier;

public class DebugScreenEntryList {
    public boolean isCurrentlyEnabled(Identifier id) { throw new UnsupportedOperationException(); }
    public boolean toggleStatus(Identifier id) { throw new UnsupportedOperationException(); }
    public void setOverlayVisible(boolean visible) { throw new UnsupportedOperationException(); }
    public boolean isOverlayVisible() { throw new UnsupportedOperationException(); }
    // 26.4
    public boolean isCurrentlyEnabled(net.minecraft.resources.ResourceKey<DebugScreenEntry> key) { throw new UnsupportedOperationException(); }
    public boolean toggleStatus(net.minecraft.resources.ResourceKey<DebugScreenEntry> key) { throw new UnsupportedOperationException(); }
    public void setStatus(net.minecraft.resources.ResourceKey<DebugScreenEntry> key, DebugScreenEntryStatus status) { throw new UnsupportedOperationException(); }
    public DebugScreenEntryStatus getStatus(net.minecraft.resources.ResourceKey<DebugScreenEntry> key) { throw new UnsupportedOperationException(); }
}
