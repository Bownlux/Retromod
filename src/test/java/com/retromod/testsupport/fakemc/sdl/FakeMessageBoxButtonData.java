/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

import java.nio.ByteBuffer;

/** Stands in for {@code SDL_MessageBoxButtonData}: one button's flags, ID and label. */
public final class FakeMessageBoxButtonData extends FakeStruct {
    public int flags;
    public int id;
    public String label;

    public static Buffer calloc(int count, FakeMemoryStack stack) {
        return new Buffer(count);
    }

    public FakeMessageBoxButtonData flags(int value) {
        flags = value;
        return this;
    }

    public FakeMessageBoxButtonData buttonID(int value) {
        id = value;
        return this;
    }

    public FakeMessageBoxButtonData text(ByteBuffer value) {
        label = SdlFakeState.text(value);
        return this;
    }

    /** Stands in for {@code SDL_MessageBoxButtonData.Buffer}. */
    public static final class Buffer {
        public final FakeMessageBoxButtonData[] buttons;

        Buffer(int count) {
            buttons = new FakeMessageBoxButtonData[count];
            for (int index = 0; index < count; index++) buttons[index] = new FakeMessageBoxButtonData();
        }

        public FakeStruct get(int index) {
            return buttons[index];
        }
    }
}
