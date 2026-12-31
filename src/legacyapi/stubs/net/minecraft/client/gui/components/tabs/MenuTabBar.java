// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.components.tabs;

import net.minecraft.network.chat.Component;

public class MenuTabBar extends TabNavigationBar {
    public static Builder builder(TabManager manager, int width) { throw new UnsupportedOperationException(); }

    public static class Builder extends TabNavigationBar.Builder {
        public Builder addTab(Component title, Tab tab) { throw new UnsupportedOperationException(); }
        public MenuTabBar build() { throw new UnsupportedOperationException(); }
    }

    public static class MenuTabButton extends net.minecraft.client.gui.components.TabButton {
        public MenuTabButton(TabManager manager, Tab tab, int width, int height, Component title) { throw new UnsupportedOperationException(); }
    }
    // 26.4
    public MenuTabBar(int x, int y, int width, int height, TabManager manager,
            java.util.Map<TabNavigationBar.Align, TabNavigationBar.TabGroup> groups, Component name) { throw new UnsupportedOperationException(); }
}
