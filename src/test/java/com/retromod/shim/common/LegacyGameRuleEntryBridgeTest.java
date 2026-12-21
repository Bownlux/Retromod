/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.core.RetromodVersion;
import com.retromod.polyfill.minecraft.vanilla.MinecraftVanillaPolyfill;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A game rule packet entry built from a registry key, as 26.4 and older built it, works on 26.4.1's holder form. */
class LegacyGameRuleEntryBridgeTest {

    private static final String HELPER = LegacyGameRuleEntryBridge.HELPER;
    private static final String ENTRY = LegacyGameRuleEntryBridge.ENTRY;
    // The mod's own lookup of the key, which runs before the entry is built and stays as it is.
    private static final String KEY_LOOKUP = "net/minecraft/resources/Keys.rule(Ljava/lang/String;)Lnet/minecraft/resources/ResourceKey;";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;
    private final RetromodTransformer transformer = RetromodTransformer.getInstance();

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        transformer.setModSourceVersion(null);
        transformer.clearRedirectsForTesting();
    }

    @Test
    @DisplayName("On 26.4.1 the old constructor and gameRuleKey() call the rebuilt helper; on 26.4 they stay")
    void callsFollowTheHost(@TempDir Path dir) throws Exception {
        Map<String, byte[]> on2641 = translate(dir.resolve("a"), "26.4.1", "26.4");
        assertEquals(List.of(KEY_LOOKUP, HELPER + ".entry(Lnet/minecraft/resources/ResourceKey;Ljava/lang/String;)L" + ENTRY + ";"),
                BridgeHarness.calls(on2641.get("mod/Rules"), "make"));
        assertEquals(List.of(HELPER + ".gameRuleKey(L" + ENTRY + ";)Lnet/minecraft/resources/ResourceKey;"),
                BridgeHarness.calls(on2641.get("mod/Rules"), "key"));

        Map<String, byte[]> on264 = translate(dir.resolve("b"), "26.4", "26.3");
        assertEquals(List.of(KEY_LOOKUP, ENTRY + ".<init>(Lnet/minecraft/resources/ResourceKey;Ljava/lang/String;)V"),
                BridgeHarness.calls(on264.get("mod/Rules"), "make"), "26.4 still has the key constructor");
        assertFalse(transformer.getSyntheticClasses().containsKey(HELPER), "26.4 gets no helper");
    }

    @Test
    @DisplayName("The entry holds the registry's own holder for the key, as 26.4.1's game rules screen builds it")
    void theEntryCarriesTheRegisteredRule(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> mod = translate(dir.resolve("mod"), "26.4.1", "26.4");
        BridgeHarness.Run run = new BridgeHarness.Run(BridgeHarness.compile(dir.resolve("host"), HOST_2641), mod);

        Object entry = run.call("mod/Rules", "make", "minecraft:keep_inventory", "true");
        Object registered = run.call("net/minecraft/core/registries/BuiltInRegistries", "keepInventory");
        assertSame(registered, entry.getClass().getMethod("gameRule").invoke(entry), "the holder the registry hands out");
        assertEquals("true", entry.getClass().getMethod("value").invoke(entry));
        assertEquals("minecraft:keep_inventory", String.valueOf(run.call("mod/Rules", "key", entry)),
                "gameRuleKey() reads the key back from the holder");
    }

    @Test
    @DisplayName("A key the registry lacks fails where the entry is built, since 26.4.1 cannot send it")
    void anUnknownRuleIsRefusedWithItsKey(@TempDir Path dir) throws Exception {
        Map<String, byte[]> mod = translate(dir.resolve("mod"), "26.4.1", "26.4");
        BridgeHarness.Run run = new BridgeHarness.Run(BridgeHarness.compile(dir.resolve("host"), HOST_2641), mod);

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> run.call("mod/Rules", "make", "mymod:no_such_rule", "1"));
        assertTrue(refused.getMessage().contains("mymod:no_such_rule"), refused.getMessage());
    }

    @Test
    @DisplayName("The bridge registers where the host's entry takes a holder; offline the target decides")
    void gateReadsTheHost() {
        assertTrue(LegacyGameRuleEntryBridge.hostTakesHolders(entryWith(LegacyGameRuleEntryBridge.NEW_INIT)));
        assertFalse(LegacyGameRuleEntryBridge.hostTakesHolders(entryWith(LegacyGameRuleEntryBridge.OLD_INIT)), "26.4");

        RetromodVersion.TARGET_MC_VERSION = "26.4";
        assertFalse(LegacyGameRuleEntryBridge.hostTakesHolders(null));
        RetromodVersion.TARGET_MC_VERSION = "26.4.1";
        assertTrue(LegacyGameRuleEntryBridge.hostTakesHolders(null));
        RetromodVersion.TARGET_MC_VERSION = "1.21.1";
        assertFalse(LegacyGameRuleEntryBridge.hostTakesHolders(null), "a host with no such packet");
    }

    // The mod compiled against 26.4's entry and transformed through the vanilla polyfill, which every mod takes.
    private Map<String, byte[]> translate(Path dir, String target, String modVersion) throws Exception {
        return BridgeHarness.transform(target, t -> {
            t.setModSourceVersion(modVersion);
            new MinecraftVanillaPolyfill().registerPolyfills(t);
        }, BridgeHarness.only(BridgeHarness.compile(dir, OLD_264), "mod/"));
    }

    private static ClassNode entryWith(String constructor) {
        ClassNode entry = new ClassNode();
        entry.name = ENTRY;
        entry.methods.add(new MethodNode(Opcodes.ACC_PUBLIC, "<init>", constructor, null, null));
        return entry;
    }

    private static final Map<String, String> OLD_264 = Map.of(
            "net/minecraft/resources/ResourceKey.java", """
                    package net.minecraft.resources;
                    public final class ResourceKey<T> {}""",
            "net/minecraft/world/level/gamerules/GameRule.java", """
                    package net.minecraft.world.level.gamerules;
                    public final class GameRule<T> {}""",
            "net/minecraft/network/protocol/game/ServerboundSetGameRulePacket.java", """
                    package net.minecraft.network.protocol.game;
                    import net.minecraft.resources.ResourceKey;
                    import net.minecraft.world.level.gamerules.GameRule;
                    public record ServerboundSetGameRulePacket(java.util.List<Entry> entries) {
                        public record Entry(ResourceKey<GameRule<?>> gameRuleKey, String value) {}
                    }""",
            "mod/Rules.java", """
                    package mod;
                    import net.minecraft.network.protocol.game.ServerboundSetGameRulePacket;
                    import net.minecraft.resources.ResourceKey;
                    import net.minecraft.world.level.gamerules.GameRule;
                    public final class Rules {
                        public static ServerboundSetGameRulePacket.Entry make(String id, String value) {
                            return new ServerboundSetGameRulePacket.Entry(net.minecraft.resources.Keys.rule(id), value);
                        }
                        public static ResourceKey<GameRule<?>> key(ServerboundSetGameRulePacket.Entry entry) {
                            return entry.gameRuleKey();
                        }
                    }""",
            "net/minecraft/resources/Keys.java", """
                    package net.minecraft.resources;
                    public final class Keys {
                        public static <T> ResourceKey<T> rule(String id) { return null; }
                    }""");

    // 26.4.1's shapes: the entry holds a holder, and the registry looks keys up through HolderGetter.
    private static final Map<String, String> HOST_2641 = Map.of(
            "net/minecraft/resources/ResourceKey.java", """
                    package net.minecraft.resources;
                    public final class ResourceKey<T> {
                        private final String id;
                        ResourceKey(String id) { this.id = id; }
                        @Override public boolean equals(Object o) { return o instanceof ResourceKey<?> k && k.id.equals(id); }
                        @Override public int hashCode() { return id.hashCode(); }
                        @Override public String toString() { return id; }
                    }""",
            "net/minecraft/resources/Keys.java", """
                    package net.minecraft.resources;
                    public final class Keys {
                        public static <T> ResourceKey<T> rule(String id) { return new ResourceKey<>(id); }
                    }""",
            "net/minecraft/world/level/gamerules/GameRule.java", """
                    package net.minecraft.world.level.gamerules;
                    public final class GameRule<T> {}""",
            "net/minecraft/core/Holder.java", """
                    package net.minecraft.core;
                    import java.util.Optional;
                    import net.minecraft.resources.ResourceKey;
                    public interface Holder<T> {
                        T value();
                        Optional<ResourceKey<T>> unwrapKey();
                        final class Reference<T> implements Holder<T> {
                            private final ResourceKey<T> key; private final T value;
                            public Reference(ResourceKey<T> key, T value) { this.key = key; this.value = value; }
                            public T value() { return value; }
                            public Optional<ResourceKey<T>> unwrapKey() { return Optional.of(key); }
                        }
                    }""",
            "net/minecraft/core/HolderGetter.java", """
                    package net.minecraft.core;
                    public interface HolderGetter<T> {
                        java.util.Optional<Holder.Reference<T>> get(net.minecraft.resources.ResourceKey<T> key);
                    }""",
            "net/minecraft/core/Registry.java", """
                    package net.minecraft.core;
                    public interface Registry<T> extends HolderGetter<T> {}""",
            "net/minecraft/core/registries/BuiltInRegistries.java", """
                    package net.minecraft.core.registries;
                    import java.util.Optional;
                    import net.minecraft.core.Holder;
                    import net.minecraft.core.Registry;
                    import net.minecraft.resources.Keys;
                    import net.minecraft.resources.ResourceKey;
                    import net.minecraft.world.level.gamerules.GameRule;
                    public final class BuiltInRegistries {
                        private static final Holder.Reference<GameRule<?>> KEEP_INVENTORY =
                                new Holder.Reference<>(Keys.rule("minecraft:keep_inventory"), new GameRule<>());
                        public static final Registry<GameRule<?>> GAME_RULE = new Registry<>() {
                            public Optional<Holder.Reference<GameRule<?>>> get(ResourceKey<GameRule<?>> key) {
                                return KEEP_INVENTORY.unwrapKey().get().equals(key) ? Optional.of(KEEP_INVENTORY) : Optional.empty();
                            }
                        };
                        public static Object keepInventory() { return KEEP_INVENTORY; }
                    }""",
            "net/minecraft/network/protocol/game/ServerboundSetGameRulePacket.java", """
                    package net.minecraft.network.protocol.game;
                    import net.minecraft.core.Holder;
                    import net.minecraft.world.level.gamerules.GameRule;
                    public record ServerboundSetGameRulePacket(java.util.List<Entry> entries) {
                        public record Entry(Holder<GameRule<?>> gameRule, String value) {}
                    }""");
}
