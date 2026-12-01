/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.world.item;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.retromod.generated.LegacyEitherHolder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;

/** The 1.21.x {@code EitherHolder.codec} and {@code streamCodec}, rebuilt on 26.x types for Retromod's stand-in. */
@SuppressWarnings({"unchecked", "rawtypes"})
public final class LegacyEitherHolderCodecs {

    private LegacyEitherHolderCodecs() {}

    /** Reads a holder through the mod's own holder codec, and writes back whichever of a holder or a key the value holds. */
    public static Codec<LegacyEitherHolder> codec(ResourceKey registry, Codec holders) {
        // The key side only writes, as in 1.21.x: an id the holder codec cannot resolve, such as an
        // entry from a removed mod, is a read error, never a key-only value the mod cannot look up.
        Codec keys = ResourceKey.codec(registry).flatXmap(LegacyEitherHolderCodecs::refuseBareKey, DataResult::success);
        Codec<Either> either = Codec.either(holders, keys);
        return either.xmap(LegacyEitherHolder::new, LegacyEitherHolder::contents);
    }

    private static DataResult refuseBareKey(Object key) {
        return DataResult.error(() -> "Cannot read " + key + " as an EitherHolder value, because it names no registered entry");
    }

    /** Sends a holder through the mod's own holder stream codec, or a key by its id, behind one flag. */
    public static StreamCodec<RegistryFriendlyByteBuf, LegacyEitherHolder> streamCodec(ResourceKey registry,
            StreamCodec holders) {
        StreamCodec<RegistryFriendlyByteBuf, Either> either = ByteBufCodecs.either(holders, ResourceKey.streamCodec(registry));
        return either.map(LegacyEitherHolder::new, LegacyEitherHolder::contents);
    }
}
