// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.client.input;

public final class KeyEvent {
    // 26.3 only: SDL's layout keycode, in the position 26.2's scancode() held. key() is SDL's physical scan code.
    public int keycode() { throw new UnsupportedOperationException(); }
    // 26.3 and 26.4: the key a shortcut matches, SDL's layout keycode.
    public int shortcutKey() { throw new UnsupportedOperationException(); }
}
