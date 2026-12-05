// Compile-only stub of a NeoForge 26.2 and 26.3 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.client.event;

import java.util.function.Supplier;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;

public final class RegisterPictureInPictureRenderersEvent extends net.neoforged.bus.api.Event {
    private RegisterPictureInPictureRenderersEvent() {}
    public <T extends PictureInPictureRenderState> void register(Class<T> type, Supplier<PictureInPictureRenderer<T>> factory) {
        throw new UnsupportedOperationException();
    }
}
