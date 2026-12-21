// Compile-only stub of a 1.21.11 to 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.components;

import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

// 26.4 put a shared cycle button base under it; the members used before 26.4 stay on this class.
public class CycleButton<T> extends AbstractCycleButton<T> {
    private CycleButton() {}

    public static <T> Builder<T> builder(Function<T, Component> stringifier, Supplier<T> defaultValue) { throw new UnsupportedOperationException(); }

    public static class Builder<T> extends AbstractCycleButton.Builder<T, Builder<T>> {
        public Builder<T> withValues(java.util.Collection<T> values) { throw new UnsupportedOperationException(); }
        public Builder(Function<T, Component> stringifier, Supplier<T> defaultValue) { throw new UnsupportedOperationException(); }
        // 26.4
        public CycleButton<T> create(int x, int y, int width, int height, Component name, AbstractCycleButton.OnValueChange<T> onChange) { throw new UnsupportedOperationException(); }
    }
}
