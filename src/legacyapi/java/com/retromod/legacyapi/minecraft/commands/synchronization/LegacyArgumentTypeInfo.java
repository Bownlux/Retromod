/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands.synchronization;

import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.ArgumentType;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.network.FriendlyByteBuf;

/** The {@code ArgumentTypeInfo} 26.4 removed: how an old custom argument type writes itself into the command tree. */
public interface LegacyArgumentTypeInfo<A extends ArgumentType<?>, T extends LegacyArgumentTypeInfo.Template<A>> {

    void serializeToNetwork(T template, FriendlyByteBuf buffer);

    T deserializeFromNetwork(FriendlyByteBuf buffer);

    void serializeToJson(T template, JsonObject json);

    T unpack(A argument);

    /** The old {@code ArgumentTypeInfo.Template}: an argument's settings, rebuilt into the argument on the other side. */
    interface Template<A extends ArgumentType<?>> {

        A instantiate(CommandBuildContext context);

        LegacyArgumentTypeInfo<A, ?> type();
    }
}
