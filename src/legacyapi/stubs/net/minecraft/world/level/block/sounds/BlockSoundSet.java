// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.block.sounds;

import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;

import java.util.Optional;

// A record on the host.
public final class BlockSoundSet {
    public float volume() { throw new UnsupportedOperationException(); }
    public float pitch() { throw new UnsupportedOperationException(); }
    public Optional<Holder<SoundEvent>> breakSound() { throw new UnsupportedOperationException(); }
    public Optional<Holder<SoundEvent>> stepSound() { throw new UnsupportedOperationException(); }
    public Optional<Holder<SoundEvent>> placeSound() { throw new UnsupportedOperationException(); }
    public Optional<Holder<SoundEvent>> hitSound() { throw new UnsupportedOperationException(); }
    public Optional<Holder<SoundEvent>> fallSound() { throw new UnsupportedOperationException(); }
}
