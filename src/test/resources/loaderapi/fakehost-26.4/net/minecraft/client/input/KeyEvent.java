package net.minecraft.client.input;

/** The 26.4 shape: a key event also says whether the press repeats. */
public record KeyEvent(int key, int keycode, int modifiers, boolean repeat) {
}
