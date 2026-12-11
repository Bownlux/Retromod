/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands.synchronization;

import com.mojang.brigadier.arguments.ArgumentType;
import com.retromod.legacyapi.minecraft.commands.LegacyArgument;
import com.retromod.shim.common.embedded.LegacyLog;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.flag.FeatureFlags;

import java.util.function.Function;

/** Writes an old custom argument with its old info and reads it back. */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class LegacyArgumentCodec implements StreamCodec<RegistryFriendlyByteBuf, SerializableArgument<?>>,
        // A Function by JDK type alone, so any mod's copy of LegacyCommandNodes can ask another mod's codec.
        Function<Object, Object> {

    private final Class<?> argumentClass;
    private final LegacyArgumentTypeInfo info;
    private volatile SerializableArgument.Type type;

    LegacyArgumentCodec(Class<?> argumentClass, LegacyArgumentTypeInfo<?, ?> info) {
        this.argumentClass = argumentClass;
        this.info = info;
    }

    void attach(SerializableArgument.Type type) {
        this.type = type;
    }

    public SerializableArgument.Type type() {
        return type;
    }

    /** The 26.4 wrapper for an argument of exactly this codec's class, as old lookups matched by class; else null. */
    @Override
    public Object apply(Object argument) {
        if (argument == null || argument.getClass() != argumentClass) return null;
        return new LegacyArgument(this, (ArgumentType<?>) argument).toBrigadier();
    }

    @Override
    public void encode(RegistryFriendlyByteBuf buffer, SerializableArgument<?> value) {
        info.serializeToNetwork(info.unpack(((LegacyArgument) value).original()), buffer);
    }

    @Override
    public SerializableArgument<?> decode(RegistryFriendlyByteBuf buffer) {
        LegacyArgumentTypeInfo.Template template = info.deserializeFromNetwork(buffer);
        return new LegacyArgument(this, instantiate(template));
    }

    // 26.4 build contexts carry only features; an argument that needs more stays a plain string on this side.
    private ArgumentType<?> instantiate(LegacyArgumentTypeInfo.Template template) {
        try {
            return template.instantiate(CommandBuildContext.simple(FeatureFlags.VANILLA_SET));
        } catch (RuntimeException | LinkageError failed) {
            LegacyLog.warnOnce("argument-instantiate:" + argumentClass.getName(), "Could not rebuild the command argument "
                    + argumentClass.getName() + " on this side (" + failed + "). It is typed as plain text here; the "
                    + "server still checks it.");
            return StringArgument.greedyString();
        }
    }
}
