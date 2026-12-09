/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.shim.common;

import com.retromod.core.ClassResourceInspector;
import com.retromod.core.RetromodTransformer;
import org.objectweb.asm.tree.ClassNode;

import java.util.function.Function;

/** Answers 1.21.1 codec fields a host removed, {@code ItemStack.LIST_STREAM_CODEC} and the profile codec without properties. */
public final class LegacyRemovedCodecsBridge {

    static final String ITEM_STACK = "net/minecraft/world/item/ItemStack";
    static final String EXTRA_CODECS = "net/minecraft/util/ExtraCodecs";
    static final String REBUILT = RebuiltApiClasses.ROOT + "minecraft/util/LegacyRemovedCodecs";

    private LegacyRemovedCodecsBridge() {}

    public static void register(RetromodTransformer t) {
        register(t, ClassResourceInspector::read);
    }

    /** Each field only on a host that lacks it and has the codec its rebuild reads. */
    static void register(RetromodTransformer t, Function<String, ClassNode> host) {
        boolean stackList = lacksButHas(host.apply(ITEM_STACK), "LIST_STREAM_CODEC", "STREAM_CODEC");
        // STORED_GAME_PROFILE came with the record GameProfile whose id() and name() the rebuild reads.
        boolean profile = lacksButHas(host.apply(EXTRA_CODECS), "GAME_PROFILE_WITHOUT_PROPERTIES", "STORED_GAME_PROFILE");
        if (!stackList && !profile) return;
        RebuiltApiClasses.registerTree(t, REBUILT);
        if (stackList) {
            t.registerStaticFieldBridge(ITEM_STACK, "LIST_STREAM_CODEC", REBUILT, "stackList",
                    "()Lnet/minecraft/network/codec/StreamCodec;", null, null);
        }
        if (profile) {
            t.registerStaticFieldBridge(EXTRA_CODECS, "GAME_PROFILE_WITHOUT_PROPERTIES", REBUILT, "profileWithoutProperties",
                    "()Lcom/mojang/serialization/MapCodec;", null, null);
        }
    }

    private static boolean lacksButHas(ClassNode type, String removed, String kept) {
        if (type == null) return false;
        boolean hasRemoved = type.fields.stream().anyMatch(f -> f.name.equals(removed));
        boolean hasKept = type.fields.stream().anyMatch(f -> f.name.equals(kept));
        return !hasRemoved && hasKept;
    }
}
