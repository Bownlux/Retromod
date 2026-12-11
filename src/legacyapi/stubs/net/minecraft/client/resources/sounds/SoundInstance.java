// Compile-only stub of a 26.3 and 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.client.resources.sounds;

public interface SoundInstance {
    Sound getSound();
    // 26.4 only.
    boolean resolveAndSelectSound(net.minecraft.client.sounds.SoundManager manager);
    net.minecraft.client.sounds.WeighedSoundEvents getSoundEvent();
}
