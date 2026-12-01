/*
 * Retromod Test Mod
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.testmod.tests;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.retromod.testmod.Test;
import com.retromod.testmod.TestResult;
import net.minecraft.class_9791;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;

import java.util.Optional;

/**
 * #440: Mortaar's debug overlay mixin calls its own static {@code BuggerScreen.render(GuiGraphics)},
 * on a class that only ends in "Screen", and Envelope builds its seal components with
 * {@code EitherHolder.codec}. The 26.1 render rule renamed the call but not the declaration, and the
 * codec threw on 26.x.
 *
 * <p>The codec check runs on hosts from 1.21.11, where the class is the host's own or Retromod's
 * stand-in. It writes a key-only value and reads it back through the item registry's holder codec.
 */
public final class Test96OwnScreenHelperAndEitherCodec implements Test {

    @Override
    public String description() {
        return "#440 a mod helper named like a screen keeps its render, and EitherHolder.codec round-trips";
    }

    @Override
    public TestResult run() {
        String failure;
        try {
            failure = OverlayCaller.draw() ? null : "OverlayScreen.render returned false";
        } catch (LinkageError e) {
            failure = "OverlayScreen.render did not link: " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        if (failure == null && hostHasIdentifier()) failure = EitherHolderCodec.roundTrip();
        return failure == null ? TestResult.success() : TestResult.fail(failure);
    }

    /** A mod helper with a screen's name and a render method, which is not a screen. */
    static final class OverlayScreen {
        static boolean render(DrawContext graphics) {
            return graphics == null;
        }
    }

    /** Calls the helper from another class, as the overlay mixin does. */
    static final class OverlayCaller {
        static boolean draw() {
            return OverlayScreen.render(null);
        }
    }

    /** Holds the calls, so a type a host lacks fails this test instead of loading the suite. */
    private static final class EitherHolderCodec {
        static String roundTrip() {
            RegistryKey<Item> stone = RegistryKey.of(RegistryKeys.ITEM, new Identifier("minecraft", "stone"));
            Codec<class_9791<Item>> codec = class_9791.method_60736(RegistryKeys.ITEM, Registries.ITEM.createEntryCodec());
            Optional<JsonElement> written = codec.encodeStart(JsonOps.INSTANCE, new class_9791<>(stone)).result();
            if (written.isEmpty() || !"minecraft:stone".equals(written.get().getAsString())) {
                return "EitherHolder.codec wrote " + written + " for a key-only value";
            }
            Optional<class_9791<Item>> read = codec.parse(JsonOps.INSTANCE, written.get()).result();
            if (read.isEmpty()) return "EitherHolder.codec could not read back " + written.get();
            return read.get().method_67385().equals(Optional.of(stone)) ? null
                    : "EitherHolder.codec read back " + read.get() + " instead of the stone item";
        }
    }

    /** {@code Identifier} is the 1.21.11 name, so its presence marks a host this case applies to. */
    private static boolean hostHasIdentifier() {
        try {
            Class.forName("net.minecraft.resources.Identifier", false,
                    Test96OwnScreenHelperAndEitherCodec.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }
}
