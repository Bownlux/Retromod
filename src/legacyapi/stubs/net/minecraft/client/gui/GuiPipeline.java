// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.gui;

import com.mojang.blaze3d.pipeline.RenderPipeline;

import java.util.function.Supplier;

public class GuiPipeline {
    public static final GuiPipeline DEFAULT = null;
    public static final GuiPipeline INVERT = null;
    public static final GuiPipeline TEXT_HIGHLIGHT = null;
    public static final GuiPipeline TEXTURED = null;
    public static final GuiPipeline TEXTURED_PREMULTIPLIED_ALPHA = null;
    public static final GuiPipeline OPAQUE_TEXTURED_BACKGROUND = null;
    public static final GuiPipeline NAUSEA_OVERLAY = null;
    public static final GuiPipeline TEXT = null;
    public static final GuiPipeline TEXT_GRAYSCALE = null;
    public static final GuiPipeline VIGNETTE = null;
    public static final GuiPipeline CROSSHAIR = null;
    public static final GuiPipeline MOJANG_LOGO = null;

    private GuiPipeline() {}

    public static GuiPipeline of(Supplier<RenderPipeline> supplier) { throw new UnsupportedOperationException(); }

    public RenderPipeline pipeline() { throw new UnsupportedOperationException(); }
}
