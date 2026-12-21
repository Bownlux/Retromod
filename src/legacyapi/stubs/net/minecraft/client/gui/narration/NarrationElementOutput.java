// Compile-only stub of a 26.3 and 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.narration;

public interface NarrationElementOutput {
    default void add(NarratedElementType type, net.minecraft.network.chat.Component text) { throw new UnsupportedOperationException(); }
}
