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

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 26.3's default block of noise settings is the block 26.4's material rule falls back to, else the dimension's usual stone. */
class LegacyNoiseDefaults264Test {

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("The default block is the last rule of the sequence, through rules stored as holders")
    void lastRuleOfTheSequence(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("deepslate", run.call("host/Rules", "defaultOf", "sequence-ending-on-deepslate", "water"));
        assertEquals("end_stone", run.call("host/Rules", "defaultOf", "held-end-stone", "air"));
    }

    @Test
    @DisplayName("A rule that ends on a condition names no default, so the fluid picks stone, netherrack or end stone")
    void conditionalRuleFallsBackByFluid(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("stone", run.call("host/Rules", "defaultOf", "conditional", "water"));
        assertEquals("netherrack", run.call("host/Rules", "defaultOf", "conditional", "lava"));
        assertEquals("end_stone", run.call("host/Rules", "defaultOf", "conditional", "air"));
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host());
        BridgeHarness.transform("26.4", t -> RebuiltApiClasses.registerTree(t, LegacyWorldCommands264.NOISE), Map.of(), host);
        return new BridgeHarness.Run(host, Map.of());
    }

    // 26.4's material rules, with the real descriptors the rebuilt reader names.
    private static Map<String, String> host() {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/core/Holder.java", "package net.minecraft.core; public interface Holder<T> { T value(); }");
        sources.put("net/minecraft/world/level/block/state/BlockState.java", """
                package net.minecraft.world.level.block.state;
                public class BlockState {
                    private final String name;
                    public BlockState(String name) { this.name = name; }
                    public boolean is(Object block) { return block.toString().equals(name); }
                    public boolean isAir() { return name.equals("air"); }
                    public String toString() { return name; }
                }
                """);
        sources.put("net/minecraft/world/level/block/Block.java", """
                package net.minecraft.world.level.block;
                public class Block {
                    private final String name;
                    public Block(String name) { this.name = name; }
                    public net.minecraft.world.level.block.state.BlockState defaultBlockState() { return new net.minecraft.world.level.block.state.BlockState(name); }
                    public String toString() { return name; }
                }
                """);
        sources.put("net/minecraft/world/level/block/Blocks.java", """
                package net.minecraft.world.level.block;
                public class Blocks {
                    public static final Block STONE = new Block("stone"), LAVA = new Block("lava"), NETHERRACK = new Block("netherrack"), END_STONE = new Block("end_stone");
                }
                """);
        String rules = "net/minecraft/world/level/levelgen/material/rule/";
        sources.put(rules + "MaterialRule.java", """
                package net.minecraft.world.level.levelgen.material.rule;
                public interface MaterialRule {
                    record HolderHolder(net.minecraft.core.Holder<MaterialRule> holder) implements MaterialRule {}
                }
                """);
        sources.put(rules + "BlockRule.java", """
                package net.minecraft.world.level.levelgen.material.rule;
                public record BlockRule(net.minecraft.world.level.block.state.BlockState resultState) implements MaterialRule {}
                """);
        sources.put(rules + "SequenceRule.java", """
                package net.minecraft.world.level.levelgen.material.rule;
                public record SequenceRule(java.util.List<MaterialRule> sequence) implements MaterialRule {}
                """);
        sources.put(rules + "ConditionRule.java", """
                package net.minecraft.world.level.levelgen.material.rule;
                public record ConditionRule(Object ifTrue, MaterialRule thenRun) implements MaterialRule {}
                """);
        sources.put("net/minecraft/world/level/levelgen/NoiseGeneratorSettings.java", """
                package net.minecraft.world.level.levelgen;
                import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
                public final class NoiseGeneratorSettings {
                    private final MaterialRule rule; private final String fluid;
                    public NoiseGeneratorSettings(MaterialRule rule, String fluid) { this.rule = rule; this.fluid = fluid; }
                    public net.minecraft.core.Holder<MaterialRule> materialRule() { return () -> rule; }
                    public net.minecraft.world.level.block.state.BlockState defaultFluid() { return new net.minecraft.world.level.block.state.BlockState(fluid); }
                }
                """);
        // The settings each case reads, built here so the case names stay readable.
        sources.put("host/Rules.java", """
                package host;
                import java.util.List;
                import net.minecraft.world.level.block.state.BlockState;
                import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
                import net.minecraft.world.level.levelgen.material.rule.*;
                public class Rules {
                    public static Object defaultOf(String shape, String fluid) throws Exception {
                        MaterialRule grass = new ConditionRule("surface", new BlockRule(new BlockState("grass_block")));
                        MaterialRule rule = switch (shape) {
                            case "sequence-ending-on-deepslate" -> new SequenceRule(List.of(grass, new BlockRule(new BlockState("deepslate"))));
                            case "held-end-stone" -> new MaterialRule.HolderHolder(() -> new SequenceRule(List.of(new BlockRule(new BlockState("end_stone")))));
                            default -> new SequenceRule(List.of(new BlockRule(new BlockState("bedrock")), grass));
                        };
                        Class<?> defaults = Class.forName("com.retromod.legacyapi.minecraft.world.level.levelgen.LegacyNoiseDefaults264", true, Rules.class.getClassLoader());
                        return defaults.getMethod("defaultBlock", NoiseGeneratorSettings.class).invoke(null, new NoiseGeneratorSettings(rule, fluid)).toString();
                    }
                }
                """);
        return sources;
    }
}
