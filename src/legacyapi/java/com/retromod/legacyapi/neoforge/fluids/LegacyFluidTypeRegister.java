/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.neoforge.fluids;

import java.util.function.Function;
import net.minecraft.core.Registry;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** NeoForge 26.3's fluid type register: each type is built on first use, before the 26.4 fluids that read it. */
final class LegacyFluidTypeRegister extends DeferredRegister<Object> {

    LegacyFluidTypeRegister(String namespace) {
        super(LegacyFluidTypes.fluidTypeKey(), namespace);
    }

    @Override
    protected <I> DeferredHolder<Object, I> createHolder(ResourceKey<? extends Registry<Object>> registry, Identifier id) {
        return new LegacyFluidTypeHolder<>(registry, ResourceKey.create(registry, id));
    }

    @Override
    public <I> DeferredHolder<Object, I> register(String name, Function<Identifier, ? extends I> factory) {
        DeferredHolder<Object, I> holder = super.register(name, factory);
        if (holder instanceof LegacyFluidTypeHolder<I> legacy) legacy.factory(factory);
        return holder;
    }

    /** 26.4 fills no fluid type registry, so there is nothing to listen for. */
    @Override
    public void register(IEventBus bus) {
    }
}
