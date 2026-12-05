/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.minecraft;

import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/**
 * Compile-time stand-in for 1.20.2's {@code SpriteIconButton}, under its intermediary name, which this
 * 1.20.1 build cannot name otherwise. It is not packaged, so the test mod's calls keep the
 * intermediary names a 1.20.2 to 1.21.11 Fabric mod carries.
 */
public class class_8662 {

    /** {@code SpriteIconButton.Builder}, whose constructor was public until 26.2. */
    public static class class_8663 {

        public class_8663(Text message, ButtonWidget.PressAction onPress, boolean iconOnly) {
            throw new AssertionError("compile-time stand-in");
        }
    }
}
