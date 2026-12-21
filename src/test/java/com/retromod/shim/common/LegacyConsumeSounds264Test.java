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
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An old check for the consume sound override still finds vanilla's wandering trader, which answers 26.4's override instead. */
class LegacyConsumeSounds264Test {

    private static final String SOUNDS = LegacyWorldCommands264.CONSUME_SOUNDS;

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("The old instanceof and call go to the helpers, and the cast to the interface is dropped")
    void checkAndCallReachTheHelpers(@TempDir Path dir) throws Exception {
        Map<String, byte[]> mod = transformed(dir);
        assertEquals(List.of(SOUNDS + ".isOverride(Ljava/lang/Object;)Z",
                SOUNDS + ".getConsumeSound(Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/sounds/SoundEvent;",
                "java/lang/String.valueOf(Ljava/lang/Object;)Ljava/lang/String;"),
                BridgeHarness.calls(mod.get("mod/Sounds"), "consumeSound"));
        assertTrue(Arrays.stream(BridgeHarness.method(mod.get("mod/Sounds"), "consumeSound").instructions.toArray())
                .noneMatch(LegacyConsumeSounds264Test::castsToTheInterface), "a vanilla entity would fail the cast");
    }

    @Test
    @DisplayName("Vanilla's wandering trader answers through 26.4's override, an entity with none answers no, and a mod's own entity answers itself")
    void eachEntityAnswersAsOn263(@TempDir Path dir) throws Throwable {
        BridgeHarness.Run run = run(dir);
        assertEquals("trader_drink", run.call("mod/Sounds", "consumeSound", run.call("fixture/Entities", "trader"), run.call("fixture/Entities", "stack")));
        assertEquals("none", run.call("mod/Sounds", "consumeSound", run.call("fixture/Entities", "plain"), run.call("fixture/Entities", "stack")));
        Object own = run.loadClass("mod.OwnEntity").getConstructor().newInstance();
        assertEquals("own", run.call("mod/Sounds", "consumeSound", own, run.call("fixture/Entities", "stack")));
    }

    private static boolean castsToTheInterface(AbstractInsnNode insn) {
        return insn.getOpcode() == Opcodes.CHECKCAST && ((TypeInsnNode) insn).desc.equals(LegacyEntityOverrides264Adapter.CONSUME_SOUND);
    }

    private static Map<String, byte[]> transformed(Path dir) throws Exception {
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        return BridgeHarness.transform("26.4", LegacyWorldCommands264::register, BridgeHarness.only(old, "mod/"), old);
    }

    private static BridgeHarness.Run run(Path dir) throws Exception {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", LegacyWorldCommands264::register, BridgeHarness.only(old, "mod/"), host);
        return new BridgeHarness.Run(host, mod);
    }

    // SubtleEffects' shape: a check for the interface, then its sound; and a mod entity that implements the interface itself.
    private static Map<String, String> oldMod() {
        Map<String, String> sources = host(false);
        put(sources, "mod/Sounds", """
                public class Sounds {
                    public static String consumeSound(net.minecraft.world.entity.LivingEntity entity, net.minecraft.world.item.ItemStack stack) {
                        if (entity instanceof net.minecraft.world.item.component.Consumable.OverrideConsumeSound override) {
                            return String.valueOf(override.getConsumeSound(stack));
                        }
                        return "none";
                    }
                }
                """);
        put(sources, "mod/OwnEntity", """
                public class OwnEntity extends net.minecraft.world.entity.LivingEntity
                        implements net.minecraft.world.item.component.Consumable.OverrideConsumeSound {
                    public net.minecraft.sounds.SoundEvent getConsumeSound(net.minecraft.world.item.ItemStack stack) {
                        return new net.minecraft.sounds.SoundEvent("own");
                    }
                }
                """);
        return sources;
    }

    // 26.3 (the trader implements the interface) or 26.4 (it overrides LivingEntity's optional holder instead).
    private static Map<String, String> host(boolean is264) {
        Map<String, String> sources = new HashMap<>();
        put(sources, "net/minecraft/world/item/ItemStack", "public final class ItemStack {}");
        put(sources, "net/minecraft/sounds/SoundEvent", """
                public final class SoundEvent {
                    private final String name;
                    public SoundEvent(String name) { this.name = name; }
                    public String toString() { return name; }
                }
                """);
        put(sources, "net/minecraft/core/Holder", "public interface Holder<T> { T value(); }");
        put(sources, "net/minecraft/world/entity/Entity", "public class Entity {}");
        String trader = "net/minecraft/world/entity/npc/wanderingtrader/WanderingTrader";
        if (is264) {
            put(sources, "net/minecraft/world/entity/LivingEntity", """
                    public class LivingEntity extends Entity {
                        public java.util.Optional<net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent>> getConsumeSoundOverride(
                                net.minecraft.world.item.ItemStack stack) {
                            return java.util.Optional.empty();
                        }
                    }
                    """);
            put(sources, trader, """
                    public class WanderingTrader extends net.minecraft.world.entity.LivingEntity {
                        public java.util.Optional<net.minecraft.core.Holder<net.minecraft.sounds.SoundEvent>> getConsumeSoundOverride(
                                net.minecraft.world.item.ItemStack stack) {
                            return java.util.Optional.of(() -> new net.minecraft.sounds.SoundEvent("trader_drink"));
                        }
                    }
                    """);
            put(sources, "fixture/Entities", """
                    public class Entities {
                        public static Object trader() { return new net.minecraft.world.entity.npc.wanderingtrader.WanderingTrader(); }
                        public static Object plain() { return new net.minecraft.world.entity.LivingEntity(); }
                        public static Object stack() { return new net.minecraft.world.item.ItemStack(); }
                    }
                    """);
        } else {
            put(sources, "net/minecraft/world/entity/LivingEntity", "public class LivingEntity extends Entity {}");
            put(sources, "net/minecraft/world/item/component/Consumable", """
                    public final class Consumable {
                        public interface OverrideConsumeSound {
                            net.minecraft.sounds.SoundEvent getConsumeSound(net.minecraft.world.item.ItemStack stack);
                        }
                    }
                    """);
            put(sources, trader, """
                    public class WanderingTrader extends net.minecraft.world.entity.LivingEntity
                            implements net.minecraft.world.item.component.Consumable.OverrideConsumeSound {
                        public net.minecraft.sounds.SoundEvent getConsumeSound(net.minecraft.world.item.ItemStack stack) {
                            return new net.minecraft.sounds.SoundEvent("trader_drink");
                        }
                    }
                    """);
        }
        return sources;
    }

    private static void put(Map<String, String> sources, String name, String body) {
        String pkg = name.substring(0, name.lastIndexOf('/')).replace('/', '.');
        sources.put(name + ".java", "package " + pkg + ";\n" + body);
    }
}
