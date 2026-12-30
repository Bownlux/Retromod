// Compile-only stub of a 1.20 to 1.21.1 and 26.1 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.components;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.GuiGraphicsExtractor;

public interface Renderable {
    // 26.4: the extractor carries the mouse position and tick.
    default void extractRenderState(GuiGraphicsExtractor graphics) { throw new UnsupportedOperationException(); }
    void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick);

    // 1.20 to 1.21.1, abstract there; a default here so the 26.x callers' classes still compile.
    default void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) { throw new UnsupportedOperationException(); }
}
