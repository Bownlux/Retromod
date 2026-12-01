/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.util;

import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.NonNullList;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Codec fields 1.21.1 mods read that later hosts removed, rebuilt from the codecs the host still has. */
@SuppressWarnings({"unchecked", "rawtypes"})
public final class LegacyRemovedCodecs {

    private static volatile StreamCodec<RegistryFriendlyByteBuf, List<ItemStack>> stackList;
    private static volatile MapCodec<GameProfile> profileWithoutProperties;

    private LegacyRemovedCodecs() {}

    /** Old {@code ItemStack.LIST_STREAM_CODEC}: a count, then each stack, none of them empty. */
    public static StreamCodec<RegistryFriendlyByteBuf, List<ItemStack>> stackList() {
        // A NonNullList, as the old codec read it, because a mod may fill the list in place.
        if (stackList == null) {
            stackList = (StreamCodec) ItemStack.STREAM_CODEC.apply(ByteBufCodecs.collection(NonNullList::createWithCapacity));
        }
        return stackList;
    }

    /** Old {@code ExtraCodecs.GAME_PROFILE_WITHOUT_PROPERTIES}: a profile's id and name only. */
    public static MapCodec<GameProfile> profileWithoutProperties() {
        if (profileWithoutProperties == null) {
            // The id reads as text or as the int array form, and is written as text, as before.
            profileWithoutProperties = Codec.mapPair(UUIDUtil.AUTHLIB_CODEC.fieldOf("id"), ExtraCodecs.PLAYER_NAME.fieldOf("name"))
                    .xmap(pair -> new GameProfile(pair.getFirst(), pair.getSecond()), profile -> Pair.of(profile.id(), profile.name()));
        }
        return profileWithoutProperties;
    }
}
