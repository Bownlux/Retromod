// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.components;

public class Button extends AbstractWidget {
    protected static final CreateNarration DEFAULT_NARRATION = null;

    public interface OnPress {}

    public static Builder builder(net.minecraft.network.chat.Component message, OnPress onPress) { throw new UnsupportedOperationException(); }

    public static class Builder {
        public Builder bounds(int x, int y, int width, int height) { throw new UnsupportedOperationException(); }
        public Button build() { throw new UnsupportedOperationException(); }
    }
    public interface CreateNarration {}
}
