package net.minecraft.client.input;

/** {@code keycode} is the scan code, as in 26.x. */
public record KeyEvent(int key, int keycode, int modifiers) {
}
