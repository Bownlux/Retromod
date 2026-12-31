/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

/** Stands in for {@code SDLDialog}: records the dialog and answers with the paths the test chose. */
public final class FakeSdlDialog {
    public static void SDL_ShowFileDialogWithProperties(int type, FakeDialogFileCallbackI callback, long userdata, int props) {
        java.util.Map<String, Object> values = SdlFakeState.copy(SdlFakeState.properties.get(props));
        Object filters = values.get("SDL.filedialog.filters");
        FakeDialogFileFilter filter = filters == null ? null : (FakeDialogFileFilter) SdlFakeState.memory.get((Long) filters);
        synchronized (SdlFakeState.shown) {
            SdlFakeState.shown.add(new SdlFakeState.ShownDialog(type, values, filter == null ? null : filter.name,
                    filter == null ? null : filter.pattern, Thread.currentThread().getName()));
        }
        // SDL answers an error with no list at all.
        java.util.List<String> paths = SdlFakeState.answer;
        long list = paths == null ? 0L : SdlFakeState.pathList(paths);
        Runnable answer = () -> callback.invoke(userdata, list, -1);
        if (SdlFakeState.answerOnOwnThread) {
            new Thread(() -> {
                // A dialog that answers through SDL's events answers only after a pump; the time limit keeps a broken test from hanging.
                if (SdlFakeState.answerAfterFirstPump) awaitFirstPump();
                answer.run();
            }, "fake-sdl-dialog").start();
        } else {
            answer.run();
        }
    }

    private static void awaitFirstPump() {
        try {
            SdlFakeState.firstPump.await(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }
}
