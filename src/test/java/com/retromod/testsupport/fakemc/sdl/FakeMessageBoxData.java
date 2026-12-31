/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

import java.nio.ByteBuffer;

/** Stands in for {@code SDL_MessageBoxData}: the box's icon flags, texts and buttons. */
public final class FakeMessageBoxData {
    public int flags;
    public String title;
    public String message;
    public FakeMessageBoxButtonData.Buffer buttons;

    public static FakeMessageBoxData calloc(FakeMemoryStack stack) {
        return new FakeMessageBoxData();
    }

    public FakeMessageBoxData flags(int value) {
        flags = value;
        return this;
    }

    public FakeMessageBoxData title(ByteBuffer value) {
        title = SdlFakeState.text(value);
        return this;
    }

    public FakeMessageBoxData message(ByteBuffer value) {
        message = SdlFakeState.text(value);
        return this;
    }

    public FakeMessageBoxData buttons(FakeMessageBoxButtonData.Buffer value) {
        buttons = value;
        return this;
    }
}
