/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

/** Stands in for {@code Minecraft}: runs tasks on the fake main thread, as the game's loop does. */
public final class FakeDialogMinecraft {
    private static final FakeDialogMinecraft INSTANCE = new FakeDialogMinecraft();

    public static FakeDialogMinecraft getInstance() {
        return SdlFakeState.minecraftRunning ? INSTANCE : null;
    }

    public void execute(Runnable task) {
        SdlFakeState.main.execute(task);
    }
}
