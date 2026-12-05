/*
 * Retromod Test Mod (Forge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package net.minecraft.client.gui.components;

import net.minecraft.network.chat.Component;

/**
 * Compile-time stand-in for 1.20.2's {@code SpriteIconButton}, which this 1.20.1 build cannot name
 * otherwise. It is not packaged, so the test mod's calls keep the names a 1.20.2 to 26.1 mod carries.
 */
public class SpriteIconButton {

    /** The builder, whose constructor was public until 26.2. */
    public static class Builder {

        public Builder(Component message, Button.OnPress onPress, boolean iconOnly) {
            throw new AssertionError("compile-time stand-in");
        }
    }
}
