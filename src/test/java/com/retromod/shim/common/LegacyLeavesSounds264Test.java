/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Leaves a 26.3 mod builds with an ambient sound player, or with the silent one, get the same sounds on 26.4. */
class LegacyLeavesSounds264Test {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("The silent player becomes no player, in a direct constructor call")
    void silentLeaves(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals(Optional.empty(), sounds(run.call("mod/Calls", "silent")));
    }

    @Test
    @DisplayName("A player with a sound reaches a mod's own leaves through super(), and its sound reads back as 26.3 gave it")
    void playerWithASound(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object sound = run.loadClass("net.minecraft.core.Holder").getConstructor().newInstance();
        Optional<?> player = (Optional<?>) sounds(run.call("mod/Calls", "loud", sound));
        assertTrue(player.isPresent(), "the mod's player reaches the leaves");
        assertEquals(Optional.of(sound), run.call("mod/Calls", "soundOf", player.get()));
        assertEquals(Optional.empty(), run.call("mod/Calls", "soundOf", (Object) null), "the silent player has no sound");
    }

    @Test
    @DisplayName("A constructor reference, as a codec holds one, builds the leaves with the silent player as no player")
    void constructorReference(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals(Optional.empty(), sounds(run.call("mod/Calls", "byReference")));
    }

    @Test
    @DisplayName("A player made without a sound is the silent one")
    void playerWithoutASound(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertSame(null, run.call("mod/Calls", "quiet"));
    }

    private static Object sounds(Object leaves) throws ReflectiveOperationException {
        return leaves.getClass().getField("sounds").get(leaves);
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", LegacyLeavesSounds264::register, BridgeHarness.only(old, "mod/"), host);
        return new BridgeHarness.Run(host, mod);
    }

    private static Map<String, String> oldMod() {
        Map<String, String> sources = host(false);
        sources.put("mod/MyLeaves.java", """
                package mod;
                import net.minecraft.world.level.block.LeavesBlock;
                import net.minecraft.world.level.block.sounds.AmbientLeavesBlockSoundPlayer;
                import net.minecraft.world.level.block.state.BlockBehaviour;
                public class MyLeaves extends LeavesBlock {
                    public MyLeaves(AmbientLeavesBlockSoundPlayer player) { super(player, new BlockBehaviour.Properties()); }
                }
                """);
        sources.put("mod/Calls.java", """
                package mod;
                import java.util.Optional;
                import net.minecraft.core.Holder;
                import net.minecraft.world.level.block.UntintedParticleLeavesBlock;
                import net.minecraft.world.level.block.sounds.AmbientLeavesBlockSoundPlayer;
                import net.minecraft.world.level.block.state.BlockBehaviour;
                public class Calls {
                    public static Object silent() {
                        return new UntintedParticleLeavesBlock(0.1F, null, AmbientLeavesBlockSoundPlayer.noAmbientSound(), new BlockBehaviour.Properties());
                    }
                    public static Object loud(Holder sound) {
                        return new MyLeaves(new AmbientLeavesBlockSoundPlayer(Optional.of(sound), 1, Optional.empty(), 2, 3));
                    }
                    interface Maker { Object make(float chance, net.minecraft.core.particles.ParticleOptions particle, AmbientLeavesBlockSoundPlayer player, BlockBehaviour.Properties properties); }
                    public static Object byReference() {
                        Maker maker = UntintedParticleLeavesBlock::new;
                        return maker.make(0.2F, null, AmbientLeavesBlockSoundPlayer.noAmbientSound(), new BlockBehaviour.Properties());
                    }
                    public static Object quiet() {
                        return new AmbientLeavesBlockSoundPlayer(Optional.empty(), 1, Optional.empty(), 2, 3);
                    }
                    public static Object soundOf(AmbientLeavesBlockSoundPlayer player) {
                        return player.ambientSound();
                    }
                }
                """);
        return sources;
    }

    // The leaves classes on 26.3 (a player, which may be silent) or 26.4 (an optional player, which always has a sound).
    private static Map<String, String> host(boolean is264) {
        String player = is264 ? "java.util.Optional<AmbientLeavesBlockSoundPlayer>" : "AmbientLeavesBlockSoundPlayer";
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/core/Holder.java", "package net.minecraft.core; public class Holder {}");
        sources.put("net/minecraft/core/particles/ParticleOptions.java", "package net.minecraft.core.particles; public interface ParticleOptions {}");
        sources.put("net/minecraft/world/level/block/state/BlockBehaviour.java",
                "package net.minecraft.world.level.block.state; public class BlockBehaviour { public static class Properties {} }");
        sources.put("net/minecraft/world/level/block/sounds/AmbientLeavesBlockSoundPlayer.java", is264 ? """
                package net.minecraft.world.level.block.sounds;
                import java.util.Optional;
                import net.minecraft.core.Holder;
                public class AmbientLeavesBlockSoundPlayer {
                    private final Holder sound;
                    public AmbientLeavesBlockSoundPlayer(Holder sound, int chance, Optional tag, int range, int needed) { this.sound = sound; }
                    public Holder ambientSound() { return sound; }
                }
                """ : """
                package net.minecraft.world.level.block.sounds;
                import java.util.Optional;
                public class AmbientLeavesBlockSoundPlayer {
                    public AmbientLeavesBlockSoundPlayer(Optional sound, int chance, Optional tag, int range, int needed) {}
                    public static AmbientLeavesBlockSoundPlayer noAmbientSound() { return null; }
                    public Optional ambientSound() { return null; }
                }
                """);
        sources.put("net/minecraft/world/level/block/LeavesBlock.java", """
                package net.minecraft.world.level.block;
                import net.minecraft.world.level.block.sounds.AmbientLeavesBlockSoundPlayer;
                import net.minecraft.world.level.block.state.BlockBehaviour;
                public abstract class LeavesBlock {
                    public final Object sounds;
                    public LeavesBlock(%s player, BlockBehaviour.Properties properties) { this.sounds = player; }
                }
                """.formatted(player));
        sources.put("net/minecraft/world/level/block/UntintedParticleLeavesBlock.java", """
                package net.minecraft.world.level.block;
                import net.minecraft.core.particles.ParticleOptions;
                import net.minecraft.world.level.block.sounds.AmbientLeavesBlockSoundPlayer;
                import net.minecraft.world.level.block.state.BlockBehaviour;
                public class UntintedParticleLeavesBlock extends LeavesBlock {
                    public UntintedParticleLeavesBlock(float chance, ParticleOptions particle, %s player, BlockBehaviour.Properties properties) {
                        super(player, properties);
                    }
                }
                """.formatted(player));
        return sources;
    }
}
