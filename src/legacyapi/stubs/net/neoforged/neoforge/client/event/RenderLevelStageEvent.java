// Compile-only stub of a NeoForge 26.1 to 26.3 host type for src/legacyapi; never packaged.
package net.neoforged.neoforge.client.event;

import org.joml.Matrix4fc;

public abstract class RenderLevelStageEvent {
    // NeoForge 1.21 to 1.21.10 only; the bridge checks the host before it uses it.
    public net.minecraft.client.DeltaTracker getPartialTick() { throw new UnsupportedOperationException(); }
    public Matrix4fc getModelViewMatrix() { throw new UnsupportedOperationException(); }
}
