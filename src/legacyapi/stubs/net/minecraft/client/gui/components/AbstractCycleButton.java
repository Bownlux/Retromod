// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.components;

import net.minecraft.client.OptionInstance;

public abstract class AbstractCycleButton<V> extends AbstractWidget {

    public abstract static class Builder<V, B extends Builder<V, B>> {
        public B withValues(ValueListSupplier<V> values) { throw new UnsupportedOperationException(); }
        public B withTooltip(OptionInstance.TooltipSupplier<V> tooltip) { throw new UnsupportedOperationException(); }
    }

    public interface ValueListSupplier<V> {
    }

    public interface OnValueChange<V> {
        void onValueChange(AbstractCycleButton<V> button, V value);
    }
}
