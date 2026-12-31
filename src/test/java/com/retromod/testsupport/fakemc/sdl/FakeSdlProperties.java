/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testsupport.fakemc.sdl;

import java.util.HashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Stands in for {@code SDLProperties}: each property set is a map the test can read. */
public final class FakeSdlProperties {
    private static final AtomicInteger NEXT = new AtomicInteger();

    public static int SDL_CreateProperties() {
        int id = NEXT.incrementAndGet();
        SdlFakeState.properties.put(id, new HashMap<>());
        return id;
    }

    public static void SDL_DestroyProperties(int props) {
        synchronized (SdlFakeState.destroyedProperties) {
            SdlFakeState.destroyedProperties.add(props);
        }
    }

    public static boolean SDL_SetStringProperty(int props, CharSequence name, CharSequence value) {
        SdlFakeState.properties.get(props).put(name.toString(), value.toString());
        return true;
    }

    public static boolean SDL_SetPointerProperty(int props, CharSequence name, long value) {
        SdlFakeState.properties.get(props).put(name.toString(), value);
        return true;
    }

    public static boolean SDL_SetNumberProperty(int props, CharSequence name, long value) {
        SdlFakeState.properties.get(props).put(name.toString(), value);
        return true;
    }

    public static boolean SDL_SetBooleanProperty(int props, CharSequence name, boolean value) {
        SdlFakeState.properties.get(props).put(name.toString(), value);
        return true;
    }
}
