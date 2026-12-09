/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.RetromodTransformer;
import com.retromod.shim.ShimRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 26.1 moved {@code BlockAndTintGetter} into the client package, so on a dedicated server the first
 * common class that checks a level against it fails to verify. Porting Lib's fluid type did exactly
 * that during Sophisticated Core's initialization (#249).
 */
class DedicatedServerTintGetterShimTest {

    @AfterEach
    void clearRedirects() {
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    void appliesOnlyOnAHostWithTheLightGetterButNoClientTintGetter() {
        assertTrue(DedicatedServerTintGetterShim.appliesToHost(false, true),
                "a 26.x dedicated server has the light getter and no client tint getter");
        assertFalse(DedicatedServerTintGetterShim.appliesToHost(true, true),
                "a client keeps the real type, because block color code still uses it");
        assertFalse(DedicatedServerTintGetterShim.appliesToHost(false, false),
                "an offline transform sees neither class and must not guess");
    }

    @Test
    void isHeldBackBelow26_1() {
        DedicatedServerTintGetterShim shim = new DedicatedServerTintGetterShim();
        assertFalse(ShimRegistry.isAvailableOnHost(shim, "1.21.11"),
                "before 26.1 every level still implements the common BlockAndTintGetter");
        assertTrue(ShimRegistry.isAvailableOnHost(shim, "26.1.2"));
    }

    @Test
    @DisplayName("On a client, a mod animal's spawn rule runs the rebuilt brightness check on a server level")
    void clientAnimalSpawnRuleRunsOnAServerLevel(@TempDir Path dir) throws Throwable {
        // 1.21.1's shape after the 26.1 class move: every level is still a tint getter.
        Map<String, byte[]> mod = BridgeHarness.only(BridgeHarness.compile(dir.resolve("old"), Map.of(
                "net/minecraft/core/BlockPos.java", "package net.minecraft.core; public class BlockPos {}",
                "net/minecraft/client/renderer/block/BlockAndTintGetter.java", """
                        package net.minecraft.client.renderer.block;
                        public interface BlockAndTintGetter {}""",
                "net/minecraft/server/level/ServerLevel.java", """
                        package net.minecraft.server.level;
                        public class ServerLevel implements net.minecraft.client.renderer.block.BlockAndTintGetter {
                            public ServerLevel(int light) {}
                        }""",
                "net/minecraft/world/entity/animal/Animal.java", """
                        package net.minecraft.world.entity.animal;
                        public class Animal {
                            protected static boolean isBrightEnoughToSpawn(net.minecraft.client.renderer.block.BlockAndTintGetter level,
                                    net.minecraft.core.BlockPos pos) { return false; }
                        }""",
                "mod/Pigeon.java", """
                        package mod;
                        public class Pigeon extends net.minecraft.world.entity.animal.Animal {
                            public static boolean spawnsAt(int light) {
                                return isBrightEnoughToSpawn(new net.minecraft.server.level.ServerLevel(light), new net.minecraft.core.BlockPos());
                            }
                        }""")), "mod/");
        // 26.3's shape: a server level is only a light getter, and the client tint getter extends it.
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("host"), Map.of(
                "net/minecraft/core/BlockPos.java", "package net.minecraft.core; public class BlockPos {}",
                "net/minecraft/world/level/BlockAndLightGetter.java", """
                        package net.minecraft.world.level;
                        public interface BlockAndLightGetter { int getRawBrightness(net.minecraft.core.BlockPos pos, int darkening); }""",
                "net/minecraft/client/renderer/block/BlockAndTintGetter.java", """
                        package net.minecraft.client.renderer.block;
                        public interface BlockAndTintGetter extends net.minecraft.world.level.BlockAndLightGetter {}""",
                "net/minecraft/server/level/ServerLevel.java", """
                        package net.minecraft.server.level;
                        public class ServerLevel implements net.minecraft.world.level.BlockAndLightGetter {
                            private final int light;
                            public ServerLevel(int light) { this.light = light; }
                            public int getRawBrightness(net.minecraft.core.BlockPos pos, int darkening) { return light; }
                        }""",
                "net/minecraft/world/entity/animal/Animal.java", """
                        package net.minecraft.world.entity.animal;
                        public class Animal {
                            protected static boolean isBrightEnoughToSpawn(net.minecraft.world.level.BlockAndLightGetter level,
                                    net.minecraft.core.BlockPos pos) { return true; }
                        }"""));

        Map<String, byte[]> bridged = BridgeHarness.transform("26.3",
                DedicatedServerTintGetterShim::registerClientAnimalSpawns, mod, host);
        BridgeHarness.Run run = new BridgeHarness.Run(host, bridged);
        assertEquals(true, run.call("mod/Pigeon", "spawnsAt", 12), "raw light 12 is bright enough");
        assertEquals(false, run.call("mod/Pigeon", "spawnsAt", 5), "raw light 5 is too dark");
    }

    @Test
    void registersNothingWhenTheHostCannotBeRead() {
        RetromodTransformer transformer = RetromodTransformer.getInstance();
        transformer.clearRedirectsForTesting();
        new DedicatedServerTintGetterShim().registerRedirects(transformer);
        assertNull(transformer.getClassRedirects().get(DedicatedServerTintGetterShim.CLIENT_TINT_GETTER),
                "the unit-test classpath has no Minecraft, so the redirect must stay off");
    }
}
