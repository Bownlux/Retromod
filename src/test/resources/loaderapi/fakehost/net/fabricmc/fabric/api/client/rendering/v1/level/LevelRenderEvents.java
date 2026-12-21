package net.fabricmc.fabric.api.client.rendering.v1.level;

/** Level render callbacks in their 26.4 shape, each with its phase's context. */
public final class LevelRenderEvents {
    private LevelRenderEvents() {}

    @FunctionalInterface
    public interface StartMain {
        void startMain(LevelRenderPassRenderContext context);
    }

    @FunctionalInterface
    public interface AfterTranslucentFeatures {
        void afterTranslucentFeatures(LevelTranslucentRenderContext context);
    }

    @FunctionalInterface
    public interface CollectSubmits {
        void collectSubmits(LevelSubmitContext context);
    }

    @FunctionalInterface
    public interface EndMain {
        void endMain(LevelRenderPassRenderContext context);
    }
}
