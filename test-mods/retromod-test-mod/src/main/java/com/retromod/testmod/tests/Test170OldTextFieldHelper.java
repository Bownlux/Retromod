/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.client.util.SelectionManager;

import java.util.concurrent.atomic.AtomicReference;

/** A mod edits its own text with the game's text field helper, which 26.4 removed and Retromod rebuilds. */
public final class Test170OldTextFieldHelper implements Test {

    @Override
    public String description() {
        return "an old text field helper inserts, deletes and cuts text";
    }

    @Override
    public TestResult run() {
        try {
            AtomicReference<String> text = new AtomicReference<>("");
            AtomicReference<String> clipboard = new AtomicReference<>("");
            SelectionManager field = new SelectionManager(text::get, text::set, clipboard::get, clipboard::set, value -> true);
            field.insert("hello");
            field.delete(-1);
            if (!text.get().equals("hell")) return TestResult.fail("insert then delete left '" + text.get() + "'");
            if (field.getSelectionStart() != 4) return TestResult.fail("the cursor is at " + field.getSelectionStart());
            field.selectAll();
            field.cut();
            if (!text.get().isEmpty() || !clipboard.get().equals("hell")) {
                return TestResult.fail("cut left '" + text.get() + "' and copied '" + clipboard.get() + "'");
            }
            return TestResult.success();
        } catch (LinkageError e) {
            return TestResult.fail(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
