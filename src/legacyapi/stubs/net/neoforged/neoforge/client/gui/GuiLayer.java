// Compile-only stub of a NeoForge 26.1 to 26.3 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.client.gui;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;

@FunctionalInterface
public interface GuiLayer {
    void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker);
    // 26.4 shape: the layer reads the frame's timing itself.
    default void render(GuiGraphicsExtractor graphics) { throw new UnsupportedOperationException(); }
}
