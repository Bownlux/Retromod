/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

import java.nio.ShortBuffer;
import java.util.Map;

/** Stands in for {@code SDLKeyboard}: a US layout for a handful of scancodes. */
public final class FakeSdlKeyboard {
    private static final int MASK = 1 << 30;
    // Scancode to the keycode a US layout gives it: letters and symbols type a character, the rest carry the scancode mask.
    private static final Map<Integer, Integer> US = Map.ofEntries(
            Map.entry(4, (int) 'a'), Map.entry(30, (int) '1'), Map.entry(51, (int) ';'), Map.entry(44, (int) ' '),
            Map.entry(40, (int) '\r'), Map.entry(225, 225 | MASK), Map.entry(89, 89 | MASK), Map.entry(88, 88 | MASK),
            Map.entry(84, 84 | MASK), Map.entry(86, 86 | MASK), Map.entry(220, 220 | MASK));

    public static int SDL_GetKeyFromScancode(int scancode, short modstate, boolean keyEvent) {
        return US.getOrDefault(scancode, 0);
    }

    public static int SDL_GetScancodeFromKey(int key, ShortBuffer modstate) {
        for (Map.Entry<Integer, Integer> entry : US.entrySet()) {
            if (entry.getValue() == key) return entry.getKey();
        }
        return 0;
    }
}
