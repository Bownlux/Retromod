// Compile-only stub of a 26.3 host type for src/legacyapi; never packaged.
package net.minecraft.world.level.levelgen.feature;

// 26.3 made Feature the configured feature itself; its type is the codec it reports.
public interface Feature {
    com.mojang.serialization.MapCodec<? extends Feature> codec();
}
