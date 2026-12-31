// Compile-only stub of a 1.21.11 to 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.components;

import java.util.function.Consumer;
import net.minecraft.client.gui.layouts.LayoutElement;

public abstract class AbstractWidget implements LayoutElement {
    protected int width;
    protected int height;
    public int getX() { throw new UnsupportedOperationException(); }
    public int getY() { throw new UnsupportedOperationException(); }
    public void setX(int x) { throw new UnsupportedOperationException(); }
    public void setY(int y) { throw new UnsupportedOperationException(); }
    public int getWidth() { throw new UnsupportedOperationException(); }
    public int getHeight() { throw new UnsupportedOperationException(); }
    public void visitWidgets(Consumer<AbstractWidget> visitor) { throw new UnsupportedOperationException(); }
    public boolean isActive() { throw new UnsupportedOperationException(); }
    public boolean isHoveredOrFocused() { throw new UnsupportedOperationException(); }
}
