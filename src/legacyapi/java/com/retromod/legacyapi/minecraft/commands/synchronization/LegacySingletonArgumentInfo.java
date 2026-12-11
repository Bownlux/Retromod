/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands.synchronization;

import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.ArgumentType;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.network.FriendlyByteBuf;

import java.util.function.Function;
import java.util.function.Supplier;

/** The {@code SingletonArgumentInfo} 26.4 removed: an argument type with no settings, rebuilt from its factory. */
public class LegacySingletonArgumentInfo<A extends ArgumentType<?>>
        implements LegacyArgumentTypeInfo<A, LegacySingletonArgumentInfo<A>.Template> {

    private final Template template;

    private LegacySingletonArgumentInfo(Function<CommandBuildContext, A> constructor) {
        this.template = new Template(constructor);
    }

    public static <T extends ArgumentType<?>> LegacySingletonArgumentInfo<T> contextFree(Supplier<T> constructor) {
        return new LegacySingletonArgumentInfo<>(context -> constructor.get());
    }

    public static <T extends ArgumentType<?>> LegacySingletonArgumentInfo<T> contextAware(
            Function<CommandBuildContext, T> constructor) {
        return new LegacySingletonArgumentInfo<>(constructor);
    }

    // A singleton has no settings, so nothing goes on the wire or into the report.
    @Override
    public void serializeToNetwork(Template template, FriendlyByteBuf buffer) {
    }

    @Override
    public void serializeToJson(Template template, JsonObject json) {
    }

    @Override
    public Template deserializeFromNetwork(FriendlyByteBuf buffer) {
        return template;
    }

    @Override
    public Template unpack(A argument) {
        return template;
    }

    /** The one template of this info. */
    public final class Template implements LegacyArgumentTypeInfo.Template<A> {

        private final Function<CommandBuildContext, A> constructor;

        public Template(Function<CommandBuildContext, A> constructor) {
            this.constructor = constructor;
        }

        @Override
        public A instantiate(CommandBuildContext context) {
            return constructor.apply(context);
        }

        @Override
        public LegacyArgumentTypeInfo<A, ?> type() {
            return LegacySingletonArgumentInfo.this;
        }
    }
}
