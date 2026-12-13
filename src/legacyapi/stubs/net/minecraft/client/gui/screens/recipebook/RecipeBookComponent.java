// Compile-only stub of a 1.20 to 1.21.1 and 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.screens.recipebook;

public abstract class RecipeBookComponent<T> {
    // 1.20 to 1.21.1, where the class is concrete and not generic.
    public void renderGhostRecipe(net.minecraft.client.gui.GuiGraphics graphics, int left, int top, boolean big, float partialTick) {
        throw new UnsupportedOperationException();
    }
    public void renderTooltip(net.minecraft.client.gui.GuiGraphics graphics, int left, int top, int mouseX, int mouseY) {
        throw new UnsupportedOperationException();
    }
    // 26.4
    public void slotClicked(net.minecraft.client.gui.components.inventory.SlotWidget widget) { throw new UnsupportedOperationException(); }
    public boolean isActive() { throw new UnsupportedOperationException(); }
    public boolean isWidthTooNarrow() { throw new UnsupportedOperationException(); }
}
