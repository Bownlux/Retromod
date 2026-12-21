// Compile-only stub of a 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.attribute;

import java.util.List;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;

// A record on the host.
public final class AmbientSounds {
    public static final AmbientSounds EMPTY = null;
    public AmbientSounds(Optional<Holder<SoundEvent>> loop, Optional<AmbientMoodSettings> mood, List<AmbientAdditionsSettings> additions) {
        throw new UnsupportedOperationException();
    }
    public Optional<Holder<SoundEvent>> loop() { throw new UnsupportedOperationException(); }
    public Optional<AmbientMoodSettings> mood() { throw new UnsupportedOperationException(); }
    public List<AmbientAdditionsSettings> additions() { throw new UnsupportedOperationException(); }
}
