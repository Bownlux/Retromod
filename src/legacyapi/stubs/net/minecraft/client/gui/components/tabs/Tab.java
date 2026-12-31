// Compile-only stub of a 26.2 to 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.components.tabs;

import java.util.function.Consumer;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.navigation.ScreenRectangle;

public interface Tab {
    void visitChildren(Consumer<AbstractWidget> visitor);
    void doLayout(ScreenRectangle area);
}
