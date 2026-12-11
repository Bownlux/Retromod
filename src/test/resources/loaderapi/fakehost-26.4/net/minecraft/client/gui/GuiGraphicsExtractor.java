package net.minecraft.client.gui;

/** A frame's GUI graphics in the 26.4 shape; the name tells test frames apart. */
public final class GuiGraphicsExtractor {
    private final String name;
    public GuiGraphicsExtractor(String name) { this.name = name; }
    // 26.4 graphics carry the cursor and frame time that older hosts passed to render callbacks.
    public int mouseX() { return 7; }
    public int mouseY() { return 9; }
    public float partialTicks() { return 0.75f; }
    public net.minecraft.client.DeltaTracker deltaTracker() { return net.minecraft.client.DeltaTracker.of(0.5f); }
    @Override public String toString() { return name; }
}
