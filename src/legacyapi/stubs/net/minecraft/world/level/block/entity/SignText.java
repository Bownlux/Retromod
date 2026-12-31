// Compile-only stub of a 1.21.11 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.block.entity;

public class SignText {
    public static final SignText EMPTY = null;
    public static final int LINES = 4;
    public net.minecraft.world.item.DyeColor getColor() { throw new UnsupportedOperationException(); }
    public boolean hasGlowingText() { throw new UnsupportedOperationException(); }
    public SignText withGlowingText(boolean glowing) { throw new UnsupportedOperationException(); }
    public SignText withColor(net.minecraft.world.item.DyeColor color) { throw new UnsupportedOperationException(); }
    public boolean hasAnyClickCommands(boolean filtered) { throw new UnsupportedOperationException(); }
    public SignText(java.util.List<net.minecraft.network.chat.Component> messages, java.util.List<net.minecraft.network.chat.Component> filtered,
            net.minecraft.world.item.DyeColor color, boolean glowing) { throw new UnsupportedOperationException(); }
    public java.util.List<net.minecraft.network.chat.Component> getMessages(boolean filtered) { throw new UnsupportedOperationException(); }
    public boolean hasMessage(boolean filtered) { throw new UnsupportedOperationException(); }
    public Mutable asMutable() { throw new UnsupportedOperationException(); }
    public static final class Mutable {
    public Mutable setLine(int line, net.minecraft.network.chat.Component message, net.minecraft.network.chat.Component filtered) { throw new UnsupportedOperationException(); }
        public Mutable setLine(int line, net.minecraft.network.chat.Component message) { throw new UnsupportedOperationException(); }
        public SignText asImmutable() { throw new UnsupportedOperationException(); }
        public Mutable setColor(net.minecraft.world.item.DyeColor color) { throw new UnsupportedOperationException(); }
        public Mutable setTextGlowing(boolean glowing) { throw new UnsupportedOperationException(); }
    }
}
