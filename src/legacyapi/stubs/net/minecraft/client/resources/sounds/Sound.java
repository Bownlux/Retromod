// Compile-only stub of a 26.3 and 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.resources.sounds;

import net.minecraft.resources.Identifier;
import net.minecraft.util.valueproviders.SampledFloat;

public class Sound {
    public Sound(Identifier location, SampledFloat volume, SampledFloat pitch, int weight, Type type, boolean stream,
            boolean preload, int attenuationDistance) { throw new UnsupportedOperationException(); }

    public enum Type { FILE }
}
