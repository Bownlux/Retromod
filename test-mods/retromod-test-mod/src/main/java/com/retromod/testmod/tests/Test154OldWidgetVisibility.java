/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/** A screen hides a button by writing its public visible flag, which 26.4 made protected. */
public final class Test154OldWidgetVisibility implements Test {

    @Override
    public String description() {
        return "an old screen writes and reads a button's visible flag";
    }

    @Override
    public TestResult run() {
        try {
            ButtonWidget button = ButtonWidget.builder(Text.literal("Hidden"), pressed -> {}).build();
            // This class is not a widget, so on 26.4 the access works only through isVisible and setVisible.
            button.visible = false;
            if (button.visible) return TestResult.fail("the button still reads as shown after it was hidden");
            button.visible = true;
            return button.visible ? TestResult.success() : TestResult.fail("the button still reads as hidden after it was shown");
        } catch (LinkageError e) {
            return TestResult.fail(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
