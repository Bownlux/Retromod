// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.components;

import net.minecraft.network.chat.Component;

// The host's superclass is LoadingButton, which extends Button.
public class SpriteIconButton extends Button {
    protected SpriteIconButton(int x, int y, int width, int height, Component message, ScaledWidgetSprites sprite,
            DisplayState state, Button.OnPress onPress, Tooltip tooltip, Button.CreateNarration narration,
            boolean switchToLoadingAfterPress) { throw new UnsupportedOperationException(); }
    public void extractContents(net.minecraft.client.gui.GuiGraphicsExtractor graphics) { throw new UnsupportedOperationException(); }

    public enum DisplayState { ICON_ONLY, TEXT_ONLY, TEXT_AND_OFFSET_ICON, TEXT_AND_ICON }

    public static class Builder<B extends Builder<B>> {
    }
}
