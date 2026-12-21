// Compile-only stub of a 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.attribute;

import java.util.Optional;
import net.minecraft.sounds.Music;

// A record on the host.
public final class BackgroundMusic {
    public static final BackgroundMusic EMPTY = null;
    public static final BackgroundMusic OVERWORLD = null;
    public BackgroundMusic(Optional<Music> defaultMusic, Optional<Music> creativeMusic, Optional<Music> underwaterMusic) {
        throw new UnsupportedOperationException();
    }
    public Optional<Music> defaultMusic() { throw new UnsupportedOperationException(); }
    public Optional<Music> creativeMusic() { throw new UnsupportedOperationException(); }
    public Optional<Music> underwaterMusic() { throw new UnsupportedOperationException(); }
}
