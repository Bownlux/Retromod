/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

/** Stands in for {@code SDLMessageBox}: records the box and answers with the button the test chose. */
public final class FakeSdlMessageBox {
    public static boolean SDL_ShowMessageBox(FakeMessageBoxData box, IntBuffer chosen) {
        List<String> buttons = new ArrayList<>();
        for (FakeMessageBoxButtonData button : box.buttons.buttons) buttons.add(button.id + " " + button.label + " " + button.flags);
        synchronized (SdlFakeState.messageBoxes) {
            SdlFakeState.messageBoxes.add(new SdlFakeState.ShownMessageBox(box.flags, box.title, box.message, buttons));
        }
        chosen.put(0, SdlFakeState.messageBoxChoice);
        return true;
    }
}
