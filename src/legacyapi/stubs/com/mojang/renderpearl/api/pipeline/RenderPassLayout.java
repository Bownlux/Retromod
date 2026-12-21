// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package com.mojang.renderpearl.api.pipeline;

import com.mojang.renderpearl.api.GpuFormat;

public class RenderPassLayout {
    public static int MAX_COLOR_ATTACHMENTS;

    private RenderPassLayout() {}

    public static RenderPassLayout simple(String name, GpuFormat first, GpuFormat... more) { throw new UnsupportedOperationException(); }

    public Subpass subpass(int index) { throw new UnsupportedOperationException(); }

    public static class Subpass {
        private Subpass() {}
    }
}
