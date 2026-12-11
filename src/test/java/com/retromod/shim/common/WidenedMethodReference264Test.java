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

/** A method reference to a member whose parameter 26.4 widened to a supertype follows the redirect, as a call does. */
class WidenedMethodReference264Test {

    private static final String BLOCK_ENTITY = "net/minecraft/world/level/block/entity/BlockEntity";

    private final String savedTarget = RetromodVersion.TARGET_MC_VERSION;

    @AfterEach
    void restore() {
        RetromodVersion.TARGET_MC_VERSION = savedTarget;
        RetromodTransformer.getInstance().clearRedirectsForTesting();
    }

    @Test
    @DisplayName("BlockEntity::getUpdateTag, made as a function of the old provider, reaches the widened method")
    void referenceFollowsAWidenedParameter(@TempDir Path dir) throws Throwable {
        Map<String, byte[]> host = BridgeHarness.compile(dir.resolve("new"), host(true));
        Map<String, byte[]> old = BridgeHarness.compile(dir.resolve("old"), oldMod());
        Map<String, byte[]> mod = BridgeHarness.transform("26.4", t -> t.registerMethodRedirect(BLOCK_ENTITY, "getUpdateTag",
                "(Lnet/minecraft/core/HolderLookup$Provider;)Ljava/lang/String;", BLOCK_ENTITY, "getUpdateTag",
                "(Lnet/minecraft/core/HolderGetter$Provider;)Ljava/lang/String;"), BridgeHarness.only(old, "mod/"), host);
        BridgeHarness.Run run = new BridgeHarness.Run(host, mod);
        Object entity = run.loadClass("net.minecraft.world.level.block.entity.BlockEntity").getConstructor().newInstance();
        Object access = run.loadClass("net.minecraft.core.Access").getConstructor().newInstance();
        assertEquals("tag for Access", run.call("mod/Calls", "viaReference", entity, access));
    }

    private static Map<String, String> oldMod() {
        Map<String, String> sources = host(false);
        sources.put("mod/Calls.java", """
                package mod;
                import java.util.function.BiFunction;
                import net.minecraft.core.RegistryAccess;
                import net.minecraft.world.level.block.entity.BlockEntity;
                public class Calls {
                    public static String viaReference(BlockEntity entity, RegistryAccess access) {
                        BiFunction<BlockEntity, RegistryAccess, String> tag = BlockEntity::getUpdateTag;
                        return tag.apply(entity, access);
                    }
                }
                """);
        return sources;
    }

    // 26.3 takes HolderLookup.Provider; 26.4 takes its supertype HolderGetter.Provider.
    private static Map<String, String> host(boolean is264) {
        Map<String, String> sources = new HashMap<>();
        sources.put("net/minecraft/core/HolderGetter.java", "package net.minecraft.core; public interface HolderGetter { interface Provider {} }");
        sources.put("net/minecraft/core/HolderLookup.java",
                "package net.minecraft.core; public interface HolderLookup { interface Provider extends HolderGetter.Provider {} }");
        sources.put("net/minecraft/core/RegistryAccess.java", "package net.minecraft.core; public interface RegistryAccess extends HolderLookup.Provider {}");
        sources.put("net/minecraft/core/Access.java", "package net.minecraft.core; public class Access implements RegistryAccess {}");
        sources.put("net/minecraft/world/level/block/entity/BlockEntity.java", """
                package net.minecraft.world.level.block.entity;
                public class BlockEntity {
                    public String getUpdateTag(net.minecraft.core.%s registries) { return "tag for " + registries.getClass().getSimpleName(); }
                }
                """.formatted(is264 ? "HolderGetter.Provider" : "HolderLookup.Provider"));
        return sources;
    }
}
