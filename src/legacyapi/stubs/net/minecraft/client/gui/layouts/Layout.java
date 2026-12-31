// Compile-only stub of a 26.2 to 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.layouts;

import java.util.function.Consumer;
import net.minecraft.client.gui.components.AbstractWidget;

public interface Layout extends LayoutElement {
    void visitChildren(Consumer<LayoutElement> visitor);
    default void visitWidgets(Consumer<AbstractWidget> visitor) { throw new UnsupportedOperationException(); }
    default void arrangeElements() { throw new UnsupportedOperationException(); }
    void removeChildren();
}
