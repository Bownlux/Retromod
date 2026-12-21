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

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The game's 26.4 calls reach a 26.3 mod's liquid placement, drop, sound and biome overrides, and the mod's own calls reach the game. */
class LegacyOverrides264AdapterTest {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("The game asks with a fluid state and the old override answers for its fluid; the mod's own call passes a state")
    void liquidPlacement(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object block = run.loadClass("mod.Tank").getConstructor().newInstance();
        assertEquals(Boolean.TRUE, run.call("net/minecraft/world/level/block/Game", "place", block, "water"));
        assertEquals(Boolean.FALSE, run.call("net/minecraft/world/level/block/Game", "place", block, "lava"));
        assertEquals(Boolean.TRUE, run.call("mod/Calls", "askVanilla"), "the old call reaches the game's default with water's state");
    }

    @Test
    @DisplayName("The game's drop call reaches the old override, whose super call and the mod's state call name no breaker")
    void drops(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object block = run.loadClass("mod.Egg").getConstructor().newInstance();
        assertEquals("egg+vanilla by null", run.call("net/minecraft/world/level/block/Game", "breakBlock", block, "player"));
        assertEquals("state by null", run.call("mod/Calls", "stateDrops"));
    }

    @Test
    @DisplayName("A block's old sound override answers 26.4's sound set query, its super call reads the block's default, and a call reads the state")
    void blockSounds(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object lamp = run.loadClass("mod.Lamp").getConstructor().newInstance();
        assertEquals("Optional[glass]", run.call("net/minecraft/world/level/block/Game", "sounds", lamp, true).toString());
        assertEquals("Optional[stone]", run.call("net/minecraft/world/level/block/Game", "sounds", lamp, false).toString(),
                "the super call reaches the game's default without coming back to the override");
        assertEquals("glass", run.call("mod/Calls", "soundOf", lamp, true).toString());
    }

    @Test
    @DisplayName("A mod interface's old liquid check becomes a default the game asks, and its super call reaches the game's default")
    void interfaceLiquidPlacement(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        Object block = run.loadClass("mod.Basic").getConstructor().newInstance();
        assertEquals(Boolean.FALSE, run.call("net/minecraft/world/level/block/Game", "place", block, "water"),
                "the mod's interface refuses water, where the game's default would place it");
        assertEquals(Boolean.FALSE, run.call("net/minecraft/world/level/block/Game", "place", block, "lava"),
                "the converted super call reaches the game's 26.4 default");
    }

    @Test
    @DisplayName("NeoForge's level-aware sound hook reaches an old level-aware override, and the mod's own call goes through the block")
    void levelAwareSounds(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir, true);
        Object block = run.loadClass("mod.Disguised").getConstructor().newInstance();
        assertEquals("Optional[wool]", run.call("net/minecraft/world/level/block/Game", "levelSounds", block, true).toString());
        assertEquals("Optional[stone]", run.call("net/minecraft/world/level/block/Game", "levelSounds", block, false).toString(),
                "the super call reaches the block extension's default without coming back to the override");
        assertEquals("wool", run.call("mod/Calls", "soundIn", block, true).toString());
    }

    @Test
    @DisplayName("Without the level-aware hook, the old override gets no bridge and the mod's own call still answers from the state")
    void levelAwareSoundsWithoutTheHook(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = transform(old, host, false);
        assertFalse(declares(mod.get("mod/Disguised"), "getSounds", LegacyOverrides264Adapter.NEW_SOUND_IN));
        BridgeHarness.Run run = new BridgeHarness.Run(host, mod);
        Object block = run.loadClass("mod.Disguised").getConstructor().newInstance();
        assertEquals("state", run.call("mod/Calls", "soundIn", block, true).toString());
    }

    @Test
    @DisplayName("With Forge 26.4's hooks, an old level-aware override answers the set and the holder query, and a call asks Forge's helper")
    void forgeLevelAwareSounds(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", t -> {
            t.enablePostProcess(LegacyOverrides264Adapter.FLAG);
            t.enablePostProcess(LegacyOverrides264Adapter.FORGE_LEVEL_SOUNDS_FLAG);
        }, BridgeHarness.only(old, "mod/"), host);
        byte[] disguised = mod.get("mod/Disguised");
        assertTrue(declares(disguised, "getSounds", LegacyOverrides264Adapter.FORGE_SOUND_SET_IN));
        assertTrue(declares(disguised, "getSoundsAsHolder", LegacyOverrides264Adapter.NEW_SOUND_IN));
        assertFalse(declares(disguised, "getSounds", LegacyOverrides264Adapter.NEW_SOUND_IN), "NeoForge's form is not added on Forge");
        ClassNode calls = new ClassNode();
        new ClassReader(mod.get("mod/Calls")).accept(calls, 0);
        boolean asksForge = calls.methods.stream().flatMap(m -> java.util.Arrays.stream(m.instructions.toArray()))
                .anyMatch(insn -> insn instanceof org.objectweb.asm.tree.MethodInsnNode call
                        && call.owner.equals(LegacyOverrides264Adapter.FORGE_SOUND_HOOKS) && call.name.equals("ofIn"));
        assertTrue(asksForge, "the mod's own level-aware call goes through the block's Forge hook");
    }

    @Test
    @DisplayName("On Forge 26.4 an old level-aware override's super call reaches the block's default instead of coming back to the override")
    void forgeLevelAwareSuperCall(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), forgeHost());
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", t -> {
            t.enablePostProcess(LegacyOverrides264Adapter.FLAG);
            t.enablePostProcess(LegacyOverrides264Adapter.FORGE_LEVEL_SOUNDS_FLAG);
        }, BridgeHarness.only(old, "mod/"), host);
        BridgeHarness.Run run = new BridgeHarness.Run(host, mod);
        Object block = run.loadClass("mod.Disguised").getConstructor().newInstance();
        String game = "net/minecraft/world/level/block/ForgeGame";
        assertEquals("Optional[wool]", run.call(game, "holder", block, true).toString());
        assertEquals("Optional[stone]", run.call(game, "holder", block, false).toString(),
                "the super call reads the block's default holder without looping through the override");
        assertEquals("wool", run.call(game, "set", block, true).toString());
        assertEquals("stone", run.call(game, "set", block, false).toString());
        assertEquals("wool", run.call("mod/Calls", "soundIn", block, true).toString());
        assertEquals("stone", run.call("mod/Calls", "soundIn", block, false).toString());
    }

    @Test
    @DisplayName("A mod's own level answers 26.4's uncached biome read at block coordinates from its old quart read")
    void uncachedBiome(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> mod = transform(BridgeHarness.compile(dir.resolve("old"), oldMod()), host, false);
        BridgeHarness.Run run = new BridgeHarness.Run(host, mod);
        Object fake = run.loadClass("mod.FakeLevel").getConstructor().newInstance();
        assertEquals("plains at 1,2,3", run.call("net/minecraft/world/level/block/Game", "biomeAt", fake, 4, 8, 12).toString(),
                "an unloaded chunk falls back to the uncached read, which reaches the old override at the quart");
        Object view = run.loadClass("mod.View").getConstructor().newInstance();
        assertEquals("view at 0,1,2", run.call("net/minecraft/world/level/block/Game", "biomeAt", view, 3, 4, 8).toString(),
                "a mod interface's old default becomes a default of the new read");
        assertTrue(declares(mod.get("mod/FakeLevel"), "getUncachedBiome", LegacyOverrides264Adapter.BIOME_AT));
        assertFalse(declares(mod.get("mod/OwnServerLevel"), "getUncachedBiome", LegacyOverrides264Adapter.BIOME_AT),
                "a server level keeps the host's read, so a super call in the old override cannot loop");
    }

    @Test
    @DisplayName("Only the NeoForge 26.4 shim turns on the level-aware sound hook; Fabric 26.4 has no such hook")
    void levelSoundsOnlyOnNeoForge() {
        RetromodVersion.TARGET_MC_VERSION = "26.4";
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        new com.retromod.shim.fabric.Fabric_26_3_to_26_4().registerRedirects(transformer);
        assertTrue(transformer.isPostProcessEnabled(LegacyOverrides264Adapter.FLAG));
        assertFalse(transformer.isPostProcessEnabled(LegacyOverrides264Adapter.LEVEL_SOUNDS_FLAG));
        transformer.clearRedirectsForTesting();
        new com.retromod.shim.neoforge.NeoForge_26_3_to_26_4().registerRedirects(transformer);
        assertTrue(transformer.isPostProcessEnabled(LegacyOverrides264Adapter.LEVEL_SOUNDS_FLAG));
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        return run(dir, false);
    }

    private static BridgeHarness.Run run(Path dir, boolean levelSounds) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        return new BridgeHarness.Run(host, transform(old, host, levelSounds));
    }

    private static Map<String, byte[]> transform(Map<String, byte[]> old, Map<String, byte[]> host, boolean levelSounds) {
        return BridgeHarness.transform("26.4", t -> {
            t.enablePostProcess(LegacyOverrides264Adapter.FLAG);
            if (levelSounds) LegacyOverrides264Adapter.registerLevelSounds(t);
        }, BridgeHarness.only(old, "mod/"), host);
    }

    private static boolean declares(byte[] bytes, String name, String desc) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node.methods.stream().anyMatch(m -> m.name.equals(name) && m.desc.equals(desc));
    }

    private static Map<String, String> oldMod() {
        Map<String, String> sources = host(false);
        sources.put("mod/Tank.java", """
                package mod;
                import net.minecraft.world.level.block.*;
                import net.minecraft.world.level.material.Fluid;
                public class Tank implements SimpleWaterloggedBlock {
                    @Override public boolean canPlaceLiquid(net.minecraft.world.entity.LivingEntity entity, net.minecraft.world.level.BlockGetter level,
                            net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState state, Fluid fluid) {
                        return fluid.name().equals("water");
                    }
                }
                """);
        sources.put("mod/Egg.java", """
                package mod;
                public class Egg extends net.minecraft.world.level.block.Block {
                    public String dropped = "";
                    @Override protected void spawnAfterBreak(net.minecraft.world.level.block.state.BlockState state, net.minecraft.server.level.ServerLevel level,
                            net.minecraft.core.BlockPos pos, net.minecraft.world.item.ItemStack stack, boolean xp) {
                        dropped = "egg+";
                        super.spawnAfterBreak(state, level, pos, stack, xp);
                    }
                }
                """);
        sources.put("mod/Lamp.java", """
                package mod;
                import com.retromod.legacyapi.minecraft.world.level.block.LegacySoundType;
                import net.minecraft.world.level.block.state.BlockState;
                public class Lamp extends net.minecraft.world.level.block.Block {
                    @Override public LegacySoundType getSoundType(BlockState state) {
                        return state.lit ? new LegacySoundType("glass") : super.getSoundType(state);
                    }
                }
                """);
        sources.put("mod/CheckedWaterlogged.java", """
                package mod;
                import net.minecraft.world.level.block.SimpleWaterloggedBlock;
                import net.minecraft.world.level.material.Fluid;
                public interface CheckedWaterlogged extends SimpleWaterloggedBlock {
                    @Override default boolean canPlaceLiquid(net.minecraft.world.entity.LivingEntity entity, net.minecraft.world.level.BlockGetter level,
                            net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState state, Fluid fluid) {
                        return !fluid.name().equals("water") && SimpleWaterloggedBlock.super.canPlaceLiquid(entity, level, pos, state, fluid);
                    }
                }
                """);
        sources.put("mod/Basic.java", "package mod; public class Basic implements CheckedWaterlogged {}");
        sources.put("mod/Disguised.java", """
                package mod;
                import com.retromod.legacyapi.minecraft.world.level.block.LegacySoundType;
                import net.minecraft.world.level.block.state.BlockState;
                public class Disguised extends net.minecraft.world.level.block.Block {
                    @Override public LegacySoundType getSoundType(BlockState state, net.minecraft.world.level.LevelReader level,
                            net.minecraft.core.BlockPos pos, net.minecraft.world.entity.Entity entity) {
                        return state.lit ? new LegacySoundType("wool") : super.getSoundType(state, level, pos, entity);
                    }
                }
                """);
        sources.put("mod/FakeLevel.java", """
                package mod;
                import net.minecraft.core.Holder;
                public class FakeLevel extends net.minecraft.world.level.Level {
                    @Override public Holder getUncachedNoiseBiome(int x, int y, int z) { return new Holder("plains at " + x + "," + y + "," + z); }
                }
                """);
        sources.put("mod/OwnServerLevel.java", """
                package mod;
                import net.minecraft.core.Holder;
                public class OwnServerLevel extends net.minecraft.server.level.ServerLevel {
                    @Override public Holder getUncachedNoiseBiome(int x, int y, int z) { return super.getUncachedNoiseBiome(x, y, z); }
                }
                """);
        sources.put("mod/BiomeView.java", """
                package mod;
                import net.minecraft.core.Holder;
                public interface BiomeView extends net.minecraft.world.level.LevelReader {
                    @Override default Holder getUncachedNoiseBiome(int x, int y, int z) { return new Holder("view at " + x + "," + y + "," + z); }
                }
                """);
        sources.put("mod/View.java", "package mod; public class View implements BiomeView {}");
        sources.put("mod/Calls.java", """
                package mod;
                import net.minecraft.world.level.block.*;
                import net.minecraft.world.level.material.Fluid;
                public class Calls {
                    public static boolean askVanilla() {
                        SimpleWaterloggedBlock vanilla = new SimpleWaterloggedBlock() {};
                        return vanilla.canPlaceLiquid(null, null, null, null, new Fluid("water"));
                    }
                    public static Object soundOf(net.minecraft.world.level.block.Block block, boolean lit) {
                        return block.getSoundType(new net.minecraft.world.level.block.state.BlockState(block, lit));
                    }
                    public static Object soundIn(net.minecraft.world.level.block.Block block, boolean lit) {
                        return block.getSoundType(new net.minecraft.world.level.block.state.BlockState(block, lit), null, null, null);
                    }
                    public static String stateDrops() {
                        net.minecraft.world.level.block.state.BlockState state = new net.minecraft.world.level.block.state.BlockState();
                        state.spawnAfterBreak(null, null, null, true);
                        return state.dropped;
                    }
                }
                """);
        return sources;
    }

    // The 26.4 game on Forge 67: the block's Forge extension asks for a sound set and a holder with the level.
    private static Map<String, String> forgeHost() {
        Map<String, String> sources = host(true);
        sources.put("net/minecraft/world/level/block/Block.java", sources.get("net/minecraft/world/level/block/Block.java")
                .replace("net.neoforged.neoforge.common.extensions.IBlockExtension", "net.minecraftforge.common.extensions.IForgeBlock"));
        sources.put("net/minecraft/world/level/block/sounds/BlockSoundSet.java",
                "package net.minecraft.world.level.block.sounds; public record BlockSoundSet(String name) { public String toString() { return name; } }");
        String place = "BlockState state, net.minecraft.world.level.LevelReader level, net.minecraft.core.BlockPos pos, "
                + "net.minecraft.world.entity.Entity entity";
        sources.put("net/minecraftforge/common/extensions/IForgeBlock.java", """
                package net.minecraftforge.common.extensions;
                import net.minecraft.world.level.block.sounds.BlockSoundSet;
                import net.minecraft.world.level.block.state.BlockState;
                public interface IForgeBlock {
                    default BlockSoundSet getSounds(%s) { return new BlockSoundSet("stone"); }
                    default java.util.Optional<?> getSoundsAsHolder(%s) { return java.util.Optional.of("stone"); }
                }
                """.formatted(place, place));
        // The rebuilt helper's contract, small: the block's holder reads as a type, and a type answers as a set or a holder.
        sources.put("com/retromod/legacyapi/forge/common/LegacyForgeSoundHooks264.java", """
                package com.retromod.legacyapi.forge.common;
                import com.retromod.legacyapi.minecraft.world.level.block.LegacySoundType;
                import java.util.Optional;
                import net.minecraft.world.level.block.sounds.BlockSoundSet;
                import net.minecraft.world.level.block.state.BlockState;
                public final class LegacyForgeSoundHooks264 {
                    public static LegacySoundType ofIn(Object block, %s) {
                        return fromHolder(((net.minecraftforge.common.extensions.IForgeBlock) block).getSoundsAsHolder(state, level, pos, entity));
                    }
                    public static LegacySoundType fromHolder(Optional<?> sounds) { return new LegacySoundType(sounds.map(String::valueOf).orElse("none")); }
                    public static Optional<?> toHolder(LegacySoundType type, Optional<?> inherited, net.minecraft.world.level.LevelReader level) {
                        return Optional.of(type.key());
                    }
                    public static BlockSoundSet toSet(LegacySoundType type, BlockSoundSet inherited, net.minecraft.world.level.LevelReader level) {
                        return new BlockSoundSet(type.key());
                    }
                }
                """.formatted(place));
        sources.put("net/minecraft/world/level/block/ForgeGame.java", """
                package net.minecraft.world.level.block;
                import net.minecraft.world.level.block.state.BlockState;
                public class ForgeGame {
                    public static Object holder(Block block, boolean lit) { return block.getSoundsAsHolder(new BlockState(block, lit), null, null, null); }
                    public static Object set(Block block, boolean lit) { return block.getSounds(new BlockState(block, lit), null, null, null); }
                }
                """);
        return sources;
    }

    // The old forms on 26.3 and the new on 26.4, with the real descriptors.
    private static Map<String, String> host(boolean is264) {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/world/level/material/Fluid.java", """
                package net.minecraft.world.level.material;
                public record Fluid(String name) { public final FluidState defaultFluidState() { return new FluidState(this); } }
                """);
        sources.put("net/minecraft/world/level/material/FluidState.java",
                "package net.minecraft.world.level.material; public record FluidState(Fluid getType) {}");
        String liquidArgs = "net.minecraft.world.entity.LivingEntity entity, net.minecraft.world.level.BlockGetter level, "
                + "net.minecraft.core.BlockPos pos, net.minecraft.world.level.block.state.BlockState state, ";
        String fluid = is264 ? "net.minecraft.world.level.material.FluidState" : "net.minecraft.world.level.material.Fluid";
        sources.put("net/minecraft/world/level/block/SimpleWaterloggedBlock.java", """
                package net.minecraft.world.level.block;
                public interface SimpleWaterloggedBlock {
                    default boolean canPlaceLiquid(%s%s fluid) { return %s; }
                }
                """.formatted(liquidArgs, fluid, is264 ? "fluid.getType().name().equals(\"water\")" : "true"));
        for (String type : new String[] {"world/entity/LivingEntity", "world/level/BlockGetter", "core/BlockPos",
                "world/item/ItemStack", "world/entity/Entity"}) {
            String pkg = type.substring(0, type.lastIndexOf('/')).replace('/', '.');
            sources.put("net/minecraft/" + type + ".java", "package net.minecraft.%s; public class %s {}".formatted(pkg, type.substring(type.lastIndexOf('/') + 1)));
        }
        String drops = "net.minecraft.world.level.block.state.BlockState state, net.minecraft.server.level.ServerLevel level, "
                + "net.minecraft.core.BlockPos pos, net.minecraft.world.item.ItemStack stack, boolean xp";
        String breaker = is264 ? ", net.minecraft.world.entity.Entity by" : "";
        sources.put("com/retromod/legacyapi/minecraft/world/level/block/LegacySoundType.java", """
                package com.retromod.legacyapi.minecraft.world.level.block;
                public record LegacySoundType(String key) { public String toString() { return key; } }
                """);
        // The rebuilt helper's contract, small: a key reads as a type, and a type answers its key.
        sources.put("com/retromod/legacyapi/minecraft/world/level/block/LegacySoundTypes264.java", """
                package com.retromod.legacyapi.minecraft.world.level.block;
                import java.util.Optional;
                public final class LegacySoundTypes264 {
                    public static LegacySoundType fromSounds(Optional<?> sounds) { return new LegacySoundType(sounds.map(String::valueOf).orElse("none")); }
                    public static Optional<?> toSounds(LegacySoundType type, Optional<?> inherited) { return Optional.of(type.key()); }
                    public static LegacySoundType ofIn(Object block, net.minecraft.world.level.block.state.BlockState state,
                            net.minecraft.world.level.LevelReader level, net.minecraft.core.BlockPos pos, net.minecraft.world.entity.Entity entity) {
                        return new LegacySoundType("state");
                    }
                }
                """);
        sources.put("net/minecraft/world/level/block/state/BlockState.java", """
                package net.minecraft.world.level.block.state;
                public class BlockState {
                    public final net.minecraft.world.level.block.Block block;
                    public final boolean lit;
                    public BlockState() { this(null, false); }
                    public BlockState(net.minecraft.world.level.block.Block block, boolean lit) { this.block = block; this.lit = lit; }
                    """ + (is264 ? "public java.util.Optional<?> getSounds() { return block.getSounds(this); }" : "") + """
                    public String dropped = "";
                    public void spawnAfterBreak(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos,
                            net.minecraft.world.item.ItemStack stack, boolean xp%s) { dropped = "state by " + %s; }
                }
                """.formatted(breaker, is264 ? "by" : "null"));
        // NeoForge's block extension: 26.4 asks for a sound set key with the level, 26.3 asked for a sound type.
        sources.put("net/neoforged/neoforge/common/extensions/IBlockExtension.java", """
                package net.neoforged.neoforge.common.extensions;
                import net.minecraft.world.level.block.state.BlockState;
                public interface IBlockExtension {
                    %s
                }
                """.formatted(is264 ? "default java.util.Optional<?> getSounds(BlockState state, net.minecraft.world.level.LevelReader level, "
                        + "net.minecraft.core.BlockPos pos, net.minecraft.world.entity.Entity entity) { return state.getSounds(); }"
                : "default com.retromod.legacyapi.minecraft.world.level.block.LegacySoundType getSoundType(BlockState state, "
                        + "net.minecraft.world.level.LevelReader level, net.minecraft.core.BlockPos pos, net.minecraft.world.entity.Entity entity) "
                        + "{ return ((net.minecraft.world.level.block.Block) this).getSoundType(state); }"));
        // A level reads biomes at block coordinates on 26.4 and at quarts on 26.3; every chunk here is unloaded.
        sources.put("net/minecraft/core/Holder.java", "package net.minecraft.core; public record Holder(String name) { public String toString() { return name; } }");
        sources.put("net/minecraft/core/QuartPos.java", """
                package net.minecraft.core;
                public final class QuartPos { public static int fromBlock(int block) { return block >> 2; } public static int toBlock(int quart) { return quart << 2; } }
                """);
        String uncached = is264 ? "getUncachedBiome" : "getUncachedNoiseBiome";
        sources.put("net/minecraft/world/level/LevelReader.java", """
                package net.minecraft.world.level;
                import net.minecraft.core.Holder;
                public interface LevelReader {
                    default Holder %s(int x, int y, int z) { return %s(x, y, z); }
                    Holder %s(int x, int y, int z);
                }
                """.formatted(is264 ? "getBiome" : "getNoiseBiome", uncached, uncached));
        sources.put("net/minecraft/world/level/Level.java", "package net.minecraft.world.level; public abstract class Level implements LevelReader {}");
        sources.put("net/minecraft/server/level/ServerLevel.java", """
                package net.minecraft.server.level;
                public class ServerLevel extends net.minecraft.world.level.Level {
                    public net.minecraft.core.Holder %s(int x, int y, int z) { return new net.minecraft.core.Holder("server biome"); }
                }
                """.formatted(uncached));
        sources.put("net/minecraft/world/level/block/Block.java", """
                package net.minecraft.world.level.block;
                public class Block implements net.neoforged.neoforge.common.extensions.IBlockExtension {
                    public String by = "";
                    %s
                    protected void spawnAfterBreak(%s%s) { this.by = "vanilla by " + %s; }
                }
                """.formatted(is264 ? "public java.util.Optional<?> getSounds(net.minecraft.world.level.block.state.BlockState state) { return java.util.Optional.of(\"stone\"); }"
                        : "public com.retromod.legacyapi.minecraft.world.level.block.LegacySoundType getSoundType(net.minecraft.world.level.block.state.BlockState state) { return null; }",
                        drops, breaker, is264 ? "by" : "null"));
        // The 26.4 game: it asks with a fluid state and drops with the breaker.
        sources.put("net/minecraft/world/level/block/Game.java", is264 ? """
                package net.minecraft.world.level.block;
                import net.minecraft.world.level.material.*;
                public class Game {
                    public static boolean place(SimpleWaterloggedBlock block, String fluid) {
                        return block.canPlaceLiquid(null, null, null, null, new Fluid(fluid).defaultFluidState());
                    }
                    public static Object sounds(Block block, boolean lit) {
                        return new net.minecraft.world.level.block.state.BlockState(block, lit).getSounds();
                    }
                    public static Object levelSounds(Block block, boolean lit) {
                        return block.getSounds(new net.minecraft.world.level.block.state.BlockState(block, lit), null, null, null);
                    }
                    public static Object biomeAt(net.minecraft.world.level.LevelReader level, int x, int y, int z) { return level.getBiome(x, y, z); }
                    public static String breakBlock(Block block, String by) throws Exception {
                        block.spawnAfterBreak(null, null, null, null, true, null);
                        return block.getClass().getField("dropped").get(block) + block.by;
                    }
                }
                """ : "package net.minecraft.world.level.block; public class Game {}");
        return sources;
    }
}
