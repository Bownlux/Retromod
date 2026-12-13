// Compile-only stub of a 26.3 and 26.4 host type for src/legacyapi; never packaged.
package com.mojang.renderpearl.api.pipeline;

public interface CompiledRenderPipeline extends com.mojang.renderpearl.util.UncheckedAutoCloseable {
    boolean isClosed();

    // 26.3 and 26.4.
    interface Pending {
        CompiledRenderPipeline finishCompile();
    }
}
