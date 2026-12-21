/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/** Old 1.20.1 screen mouse and keyboard callbacks, which 26.x reshaped around event objects, see their old arguments. */
public final class Test130OldScreenInputCallbacks implements Test {

    private static final Logger LOGGER = LoggerFactory.getLogger("Retromod-Test");
    private static final List<String> EXPECTED = List.of("click 1.5 2.5 1", "after 1.5 2.5 1", "key 65 30 2");
    private static boolean checked;

    @Override
    public String description() {
        return "old screen mouse and keyboard callbacks receive the old cursor, button and key arguments";
    }

    @Override
    public TestResult run() {
        // The per-screen events exist once a screen has initialized, so the check runs on the open screen or the next one.
        Screen open = MinecraftClient.getInstance().currentScreen;
        if (open != null) return check(open);
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            TestResult result = check(screen);
            if (result != null) {
                LOGGER.info("[Retromod-Test] Test130: {}", result.passed() ? "PASS" : "FAIL " + result.reason());
            }
        });
        return TestResult.success();
    }

    /** Registers old callbacks on {@code screen} and fires the old invokers, as a mod that forwards input does. */
    private static TestResult check(Screen screen) {
        if (checked) return null;
        checked = true;
        List<String> seen = new ArrayList<>();
        try {
            ScreenMouseEvents.allowMouseClick(screen).register((current, mouseX, mouseY, button) -> {
                seen.add("click " + mouseX + " " + mouseY + " " + button);
                return true;
            });
            ScreenMouseEvents.afterMouseClick(screen).register(new AfterClick(seen));
            ScreenKeyboardEvents.allowKeyPress(screen).register((current, key, scancode, modifiers) -> {
                seen.add("key " + key + " " + scancode + " " + modifiers);
                return true;
            });
            boolean clickAllowed = ScreenMouseEvents.allowMouseClick(screen).invoker().allowMouseClick(screen, 1.5, 2.5, 1);
            ScreenMouseEvents.afterMouseClick(screen).invoker().afterMouseClick(screen, 1.5, 2.5, 1);
            boolean keyAllowed = ScreenKeyboardEvents.allowKeyPress(screen).invoker().allowKeyPress(screen, 65, 30, 2);
            if (!clickAllowed || !keyAllowed) return TestResult.fail("an old allow callback was not asked: " + seen);
            return seen.equals(EXPECTED) ? TestResult.success() : TestResult.fail("the old callbacks saw " + seen);
        } catch (Throwable t) {
            return TestResult.fail(t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /** The old after-click callback as a class, which keeps its 1.20 method. */
    static final class AfterClick implements ScreenMouseEvents.AfterMouseClick {
        private final List<String> seen;

        AfterClick(List<String> seen) {
            this.seen = seen;
        }

        @Override
        public void afterMouseClick(Screen screen, double mouseX, double mouseY, int button) {
            seen.add("after " + mouseX + " " + mouseY + " " + button);
        }
    }
}
