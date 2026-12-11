/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.fabric.gamerule;

import com.mojang.brigadier.arguments.ArgumentType;
import com.retromod.shim.common.embedded.LegacyLog;
import java.lang.reflect.InvocationTargetException;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleBuilder;

/** Old {@code GameRuleBuilder.argumentType} calls with a brigadier type, which 26.4 builders take as Minecraft's own argument. */
public final class LegacyGameRuleArguments {

    private static final String ARGUMENTS = "net.minecraft.commands.arguments.";
    private static final String BRIGADIER = "com.mojang.brigadier.arguments.";

    private LegacyGameRuleArguments() {}

    /** An old {@code builder.argumentType(type)}. */
    public static GameRuleBuilder<?> argumentType(GameRuleBuilder<?> builder, ArgumentType<?> type) {
        Object argument = contextFree(type);
        // A type 26.4 cannot hold leaves the argument the builder made for its value type, which takes the same values.
        if (argument == null) {
            String name = type == null ? "null" : type.getClass().getName();
            LegacyLog.warnOnce("gamerule-argument:" + name, "A game rule built for an older Fabric API passes the command "
                    + "argument " + name + ", which 26.4 game rules cannot hold. The rule keeps the argument for its value "
                    + "type, so its command may accept values the mod meant to refuse.");
            return builder;
        }
        // The host method is declared on the base builder; the typed builders override it.
        try {
            GameRuleBuilder.class.getMethod("argumentType", hostClass(ARGUMENTS + "SerializableArgument$ContextFree"))
                    .invoke(builder, argument);
        } catch (InvocationTargetException failure) {
            throw new IllegalStateException("The game rule builder refused the command argument " + argument + ": "
                    + failure.getCause(), failure.getCause());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Retromod could not find GameRuleBuilder.argumentType on this Fabric API: "
                    + failure, failure);
        }
        return builder;
    }

    /** An old {@code argumentType} call on a boolean rule builder. */
    public static GameRuleBuilder.BooleanRuleBuilder argumentType(GameRuleBuilder.BooleanRuleBuilder builder,
            ArgumentType<?> type) {
        argumentType((GameRuleBuilder<?>) builder, type);
        return builder;
    }

    /** An old {@code argumentType} call on an integer rule builder. */
    public static GameRuleBuilder.IntegerRuleBuilder argumentType(GameRuleBuilder.IntegerRuleBuilder builder,
            ArgumentType<?> type) {
        argumentType((GameRuleBuilder<?>) builder, type);
        return builder;
    }

    /** An old {@code argumentType} call on a double rule builder. */
    public static GameRuleBuilder.DoubleRuleBuilder argumentType(GameRuleBuilder.DoubleRuleBuilder builder,
            ArgumentType<?> type) {
        argumentType((GameRuleBuilder<?>) builder, type);
        return builder;
    }

    /** An old {@code argumentType} call on an enum rule builder. */
    public static GameRuleBuilder.EnumRuleBuilder<?> argumentType(GameRuleBuilder.EnumRuleBuilder<?> builder,
            ArgumentType<?> type) {
        argumentType((GameRuleBuilder<?>) builder, type);
        return builder;
    }

    /** Minecraft's context-free argument for a brigadier type, or null when there is none. */
    static Object contextFree(ArgumentType<?> type) {
        if (type == null) return null;
        try {
            Object wrapped = hostWrapper(type);
            // 26.4's own factories return a brigadier wrapper around the argument a game rule holds.
            Class<?> wrapper = hostClass(ARGUMENTS + "SerializableArgument$BrigadierWrapper");
            if (!wrapper.isInstance(wrapped)) return null;
            Object argument = wrapper.getMethod("argument").invoke(wrapped);
            return hostClass(ARGUMENTS + "SerializableArgument$ContextFree").isInstance(argument) ? argument : null;
        } catch (ReflectiveOperationException failure) {
            return null;
        }
    }

    /** The 26.4 wrapper vanilla's own factory makes for a plain brigadier boolean, integer or double, with the same bounds. */
    private static Object hostWrapper(ArgumentType<?> type) throws ReflectiveOperationException {
        switch (type.getClass().getName()) {
            case BRIGADIER + "BoolArgumentType":
                return hostClass(ARGUMENTS + "BooleanArgument").getMethod("bool").invoke(null);
            case BRIGADIER + "IntegerArgumentType":
                return hostClass(ARGUMENTS + "IntegerArgument").getMethod("integer", int.class, int.class)
                        .invoke(null, bound(type, "getMinimum"), bound(type, "getMaximum"));
            case BRIGADIER + "DoubleArgumentType":
                return hostClass(ARGUMENTS + "DoubleArgument").getMethod("doubleArg", double.class, double.class)
                        .invoke(null, bound(type, "getMinimum"), bound(type, "getMaximum"));
            default:
                return type;
        }
    }

    private static Object bound(ArgumentType<?> type, String getter) throws ReflectiveOperationException {
        return type.getClass().getMethod(getter).invoke(type);
    }

    private static Class<?> hostClass(String name) throws ClassNotFoundException {
        return Class.forName(name, false, GameRuleBuilder.class.getClassLoader());
    }
}
