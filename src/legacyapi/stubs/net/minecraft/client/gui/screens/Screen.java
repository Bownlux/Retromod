// Compile-only stub of a 1.20 to 1.20.4 and 1.21.11 to 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui.screens;

public class Screen {
    protected final net.minecraft.client.Minecraft minecraft = null;
    protected Screen(net.minecraft.network.chat.Component title) { throw new UnsupportedOperationException(); }
    protected static void defaultHandleClickEvent(net.minecraft.network.chat.ClickEvent click, net.minecraft.client.Minecraft minecraft, Screen screen) { throw new UnsupportedOperationException(); }
    protected static void defaultHandleGameClickEvent(net.minecraft.network.chat.ClickEvent click, net.minecraft.client.Minecraft minecraft, Screen screen) { throw new UnsupportedOperationException(); }
    // 1.20 and 1.20.1 only.
    public void renderBackground(net.minecraft.client.gui.GuiGraphics graphics) { throw new UnsupportedOperationException(); }
    // 1.20 to 1.20.4 only.
    public void renderDirtBackground(net.minecraft.client.gui.GuiGraphics graphics) { throw new UnsupportedOperationException(); }
    // 1.20.2 to 1.21.1 only.
    public void renderBackground(net.minecraft.client.gui.GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        throw new UnsupportedOperationException();
    }
    public void extractBackground(net.minecraft.client.gui.GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) { throw new UnsupportedOperationException(); }
    public final void init(int width, int height) { throw new UnsupportedOperationException(); }
    protected void init() { throw new UnsupportedOperationException(); }
    public void onClose() { throw new UnsupportedOperationException(); }
    public void setFocused(net.minecraft.client.gui.components.events.GuiEventListener listener) { throw new UnsupportedOperationException(); }
}
