// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.particle;

import net.minecraft.core.particles.ParticleOptions;

public class ParticleResources {
    // NeoForge's access transformer makes this public.
    public interface SpriteParticleRegistration<T extends ParticleOptions> {
        ParticleProvider<T> create(SpriteSet sprites);
    }
}
