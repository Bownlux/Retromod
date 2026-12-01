/*
 * Retromod Test Mod (Forge)
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.forge;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.item.EitherHolder;
import net.minecraft.world.item.Item;

import java.util.Optional;

/**
 * #271: 26.1 removed {@code EitherHolder}, which Minepathy uses to name its syringe's damage type
 * before the registries load. This 1.20.1 build calls it in its 1.21.11 shape through a
 * compile-only stand-in. Kept out of the mod class, so a type a host lacks fails only its own check.
 */
final class RemovedEitherHolder {

    private RemovedEitherHolder() {}

    /**
     * An {@code EitherHolder} built from a key reports that key. It runs where the 26.1 stand-in
     * applies, which a host shows by having {@code delayedHolderComponent}. An older host either
     * has no such class or has its own.
     */
    static boolean keyReadsBack() {
        if (!hostDelaysHolderComponents()) return true;
        ResourceKey<DamageType> key = ResourceKey.create(Registries.DAMAGE_TYPE,
                new ResourceLocation("retromod", "test_syringe"));
        return new EitherHolder<>(key).key().equals(Optional.of(key));
    }

    /**
     * #440: Envelope builds its seal components with {@code EitherHolder.codec}, which threw on 26.x.
     * A key-only value is written as its id and read back through the item registry's holder codec.
     */
    static boolean codecRoundTrips() {
        if (!hostDelaysHolderComponents()) return true;
        ResourceKey<Item> stone = ResourceKey.create(Registries.ITEM, new ResourceLocation("minecraft", "stone"));
        com.mojang.serialization.Codec<EitherHolder<Item>> codec =
                EitherHolder.codec(Registries.ITEM, net.minecraft.core.registries.BuiltInRegistries.ITEM.holderByNameCodec());
        Optional<com.google.gson.JsonElement> written =
                codec.encodeStart(com.mojang.serialization.JsonOps.INSTANCE, new EitherHolder<>(stone)).result();
        if (written.isEmpty() || !"minecraft:stone".equals(written.get().getAsString())) return false;
        return codec.parse(com.mojang.serialization.JsonOps.INSTANCE, written.get()).result()
                .map(read -> read.key().equals(Optional.of(stone))).orElse(false);
    }

    /** #440: a mod helper with a screen's name and a render method keeps that render at its call sites. */
    static boolean ownScreenHelperRenders() {
        try {
            return OverlayCaller.draw();
        } catch (LinkageError e) {
            return false;
        }
    }

    /** A mod helper named like a screen, which is not one, as Mortaar's BuggerScreen is. */
    static final class OverlayScreen {
        static boolean render(net.minecraft.client.gui.GuiGraphics graphics) {
            return graphics == null;
        }
    }

    /** Calls the helper from another class, as Mortaar's overlay mixin does. */
    static final class OverlayCaller {
        static boolean draw() {
            return OverlayScreen.render(null);
        }
    }

    private static boolean hostDelaysHolderComponents() {
        for (java.lang.reflect.Method method : Item.Properties.class.getMethods()) {
            if (method.getName().equals("delayedHolderComponent")) return true;
        }
        return false;
    }
}
