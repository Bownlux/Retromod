// Compile-only stub of a 1.20 to 1.21.1 and 1.21.11 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.screens.inventory.tooltip;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

public interface ClientTooltipComponent {
    int getHeight(Font font);
    int getWidth(Font font);
    // 1.20 to 1.21.1.
    default void renderImage(Font font, int x, int y, net.minecraft.client.gui.GuiGraphics graphics) { throw new UnsupportedOperationException(); }
    default void extractImage(Font font, int x, int y, int width, int height, GuiGraphicsExtractor graphics) { throw new UnsupportedOperationException(); }
}
