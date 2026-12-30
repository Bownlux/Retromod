// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.components.tabs;

import net.minecraft.client.gui.components.TabButton;

public class TabNavigationBar {
    public int getWidth() { throw new UnsupportedOperationException(); }
    public void arrangeElements(int width) { throw new UnsupportedOperationException(); }

    public static class Builder {
    }

    public enum Align { LEFT_OR_TOP, CENTER, RIGHT_OR_BOTTOM }

    public static final class TabGroup {
        // Protected on the host, which only its own package can call.
        TabGroup() {}
        public void add(TabButton button, Tab tab) { throw new UnsupportedOperationException(); }
    }
}
