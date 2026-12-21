/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.forge.fml;

import java.util.function.Supplier;
import net.minecraftforge.eventbus.api.bus.BusGroup;
import net.minecraftforge.fml.ActiveModContainer;
import net.minecraftforge.fml.ModContainer;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.javafmlmod.FMLModContainer;

/** Forge 26.3's static loading-context getters on Forge 26.4, which hands each mod its context instead. */
public final class LegacyModContexts {

    private LegacyModContexts() {}

    /** {@code ModLoadingContext.get()}: a context over the mod FML has active, as Forge 26.3 returned. */
    public static ModLoadingContext get() {
        FMLJavaModLoadingContext own = javaModContext();
        // With no mod active FML names Minecraft's container, as Forge 26.3's context then answered for minecraft.
        return own != null ? own : new ModLoadingContext(ActiveModContainer.get());
    }

    /** {@code FMLJavaModLoadingContext.get()}: the active Java mod's own context, or null when none is active. */
    public static FMLJavaModLoadingContext javaModContext() {
        ModContainer active = ActiveModContainer.get();
        // A Java mod's container hands out the context Forge 26.4 passes to its constructor. Other containers have none.
        if (!(active instanceof FMLModContainer)) return null;
        return new ModLoadingContext(active).extension();
    }

    /** {@code getActiveNamespace()}: the active mod's namespace, or minecraft when none is active, as in Forge 26.3. */
    public static String activeNamespace(ModLoadingContext context) {
        return ActiveModContainer.getNamespace();
    }

    /** {@code setActiveContainer(container)}: makes the container the one FML has active, as Forge 26.3's context did. */
    public static void setActiveContainer(ModLoadingContext context, ModContainer container) {
        ActiveModContainer.set(container);
    }

    /** {@code Mod.EventBusSubscriber.Bus.bus()}: the bus group each value stood for in Forge 26.3. */
    public static Supplier<BusGroup> bus(Mod.EventBusSubscriber.Bus bus) {
        if (bus == Mod.EventBusSubscriber.Bus.FORGE) return () -> BusGroup.DEFAULT;
        if (bus != Mod.EventBusSubscriber.Bus.MOD) return () -> null;
        // Read when asked, from the mod active then, as Forge 26.3's supplier did.
        return () -> {
            FMLJavaModLoadingContext own = javaModContext();
            return own == null ? null : own.getModBusGroup();
        };
    }
}
