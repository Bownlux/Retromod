/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

/** Stands in for {@code SDL_DialogFileCallback}: the native upcall around a Java callback. */
public class FakeDialogFileCallback implements FakeDialogFileCallbackI {
    private final FakeDialogFileCallbackI delegate;

    private FakeDialogFileCallback(FakeDialogFileCallbackI delegate) {
        this.delegate = delegate;
    }

    public static FakeDialogFileCallback create(FakeDialogFileCallbackI instance) {
        return new FakeDialogFileCallback(instance);
    }

    @Override
    public void invoke(long userdata, long filelist, int filter) {
        delegate.invoke(userdata, filelist, filter);
    }
}
