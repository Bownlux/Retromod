// Compile-only stub of a 1.20 to 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.item;

public class CreativeModeTab {
    // An enum on the host.
    public static final class TabVisibility {
        public static final TabVisibility PARENT_AND_SEARCH_TABS = null;
        public static final TabVisibility PARENT_TAB_ONLY = null;
        public static final TabVisibility SEARCH_TAB_ONLY = null;
    }

    // An enum on the host.
    public static final class Row {
        public static final Row TOP = null;
        public static final Row BOTTOM = null;
    }

    public Row row() {
        throw new UnsupportedOperationException();
    }

    public int column() {
        throw new UnsupportedOperationException();
    }

    public boolean shouldDisplay() {
        throw new UnsupportedOperationException();
    }
}
