/*
 * Retromod Test Mod (Forge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.forge;

import java.util.UUID;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.UsernameCache;
import net.minecraftforge.common.util.ForgeSoundType;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.server.command.EnumArgument;
import org.slf4j.LoggerFactory;

/** The static mod context getters, the username cache, a deferred sound type and an enum argument, which Forge 26.4 removed or reshaped. */
final class ActiveModContextCase {

    private static final String CONSTRUCTION = "ModLoadingContext.get() and FMLJavaModLoadingContext.get() name this mod (construction)";
    private static final String SERVER = "UsernameCache, ForgeSoundType and EnumArgument still answer (server started)";

    private ActiveModContextCase() {}

    /** Called from the mod constructor, while FML has this mod active. */
    static void register() {
        try {
            String namespace = ModLoadingContext.get().getActiveNamespace();
            boolean javaContext = FMLJavaModLoadingContext.get() != null;
            log(CONSTRUCTION, "retromod_test_mod_forge".equals(namespace) && javaContext ? "success"
                    : "fail: namespace " + namespace + ", Java context " + javaContext);
            MinecraftForge.EVENT_BUS.addListener(ActiveModContextCase::onServerStarted);
        } catch (Throwable t) {
            log(CONSTRUCTION, "fail: " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void onServerStarted(ServerStartedEvent event) {
        try {
            // No player has joined a fresh test world, so the cache knows no random id.
            boolean unknown = !UsernameCache.containsUUID(UUID.randomUUID());
            // The supplier is read when asked, as a mod builds the type before its own sounds register.
            ForgeSoundType sounds = new ForgeSoundType(1.0F, 1.0F, () -> SoundEvents.STONE_BREAK, () -> SoundEvents.STONE_STEP,
                    () -> SoundEvents.STONE_PLACE, () -> SoundEvents.STONE_HIT, () -> SoundEvents.STONE_FALL);
            SoundEvent broken = sounds.getBreakSound();
            boolean argument = EnumArgument.enumArgument(Direction.class) != null;
            log(SERVER, unknown && broken != null && argument ? "success"
                    : "fail: cache " + unknown + ", break sound " + broken + ", argument " + argument);
        } catch (Throwable t) {
            log(SERVER, "fail: " + t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    private static void log(String what, String result) {
        LoggerFactory.getLogger("Retromod-Test-Forge").info("[Retromod-Test-Forge] {}: {}", what, result);
    }
}
