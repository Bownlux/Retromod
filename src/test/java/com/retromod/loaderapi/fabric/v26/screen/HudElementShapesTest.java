/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.loaderapi.fabric.v26.screen;

import com.retromod.loaderapi.fabric.v26.net.FakeHost;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Retromod's HUD elements answer the 26.4 draw, which passes only the graphics, as well as the older one. */
class HudElementShapesTest {

    @Test
    @DisplayName("A one-argument draw reads the frame's delta tracker from the graphics; a two-argument one passes it")
    void deltaTrackerComesFromTheDrawShape() throws Exception {
        try (FakeHost fake = FakeHost.start("26.4")) {
            Class<?> gui = fake.type("com.retromod.loaderapi.fabric.v26.screen.HostGui");
            Method read = gui.getDeclaredMethod("hudDeltaTracker", Object[].class);
            read.setAccessible(true);
            Object graphics = fake.type("net.minecraft.client.gui.GuiGraphicsExtractor").getConstructor(String.class)
                    .newInstance("frame");
            Object fromGraphics = read.invoke(null, (Object) new Object[]{graphics});
            assertEquals("tracker 0.5", String.valueOf(fromGraphics), "26.4 passes the tracker on the graphics");
            Object passed = new Object();
            assertSame(passed, read.invoke(null, (Object) new Object[]{graphics, passed}), "26.1 to 26.3 pass it");
        }
    }

    @Test
    @DisplayName("Only extractRenderState with the graphics, and the tracker before 26.4, counts as a draw")
    void onlyTheDrawIsRecognized() throws Exception {
        Method draw = Shapes.class.getMethod("extractRenderState", Object.class);
        Method update = Shapes.class.getMethod("update", Object.class);
        assertEquals(true, HostGui.isHudExtract(draw, new Object[]{"graphics"}));
        assertEquals(true, HostGui.isHudExtract(draw, new Object[]{"graphics", "tracker"}));
        assertEquals(false, HostGui.isHudExtract(update, new Object[]{"tracker"}));
        assertEquals(false, HostGui.isHudExtract(draw, null));
    }

    /** Methods named as the host's HUD element names them. */
    public interface Shapes {
        void extractRenderState(Object graphics);

        void update(Object tracker);
    }
}
