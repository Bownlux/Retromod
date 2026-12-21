/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands.synchronization;

import com.mojang.brigadier.arguments.ArgumentType;
import com.retromod.legacyapi.minecraft.commands.LegacyNoDataCodec;
import com.retromod.shim.common.embedded.LegacyLog;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** The {@code ArgumentTypeInfos} 26.4 removed, and old Fabric API's {@code ArgumentTypeRegistry}, on 26.4's argument registry. */
public final class LegacyArgumentTypeInfos {

    // This mod's own registrations; another mod's arguments are found through the host registry instead.
    private static final Map<Class<?>, LegacyArgumentTypeInfo<?, ?>> BY_CLASS = new ConcurrentHashMap<>();
    // Argument classes that already have a 26.4 type, so a second registration keeps the first.
    private static final Set<Class<?>> TYPED = ConcurrentHashMap.newKeySet();

    private LegacyArgumentTypeInfos() {}

    /** Old {@code ArgumentTypeRegistry.registerArgumentType}, as a 26.4 argument type under {@code id}. */
    public static void registerArgumentType(Identifier id, Class<?> argumentClass, LegacyArgumentTypeInfo<?, ?> info) {
        // Its network form is the old info's, so commands that use the argument reach the client.
        BY_CLASS.put(argumentClass, info);
        registerType(id, argumentClass, info);
    }

    /** NeoForge's {@code registerByClass}, which also gives the argument a 26.4 type under an id of Retromod's. */
    public static <I extends LegacyArgumentTypeInfo<?, ?>> I registerByClass(Class<?> argumentClass, I info) {
        // The mod registers the info itself, which 26.4's argument registry cannot send, so the type comes while it is open.
        BY_CLASS.put(argumentClass, info);
        registerType(classId(argumentClass), argumentClass, info);
        return info;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void registerType(Identifier id, Class<?> argumentClass, LegacyArgumentTypeInfo<?, ?> info) {
        if (!TYPED.add(argumentClass)) return;
        LegacyArgumentCodec codec = new LegacyArgumentCodec(argumentClass, info);
        SerializableArgument.Type type = new SerializableArgument.Type(LegacyNoDataCodec.instance(), codec);
        codec.attach(type);
        try {
            Registry.register((Registry) BuiltInRegistries.COMMAND_ARGUMENT_TYPE, id, type);
        } catch (RuntimeException refused) {
            // A frozen or duplicate entry: the argument keeps no 26.4 form, and 26.4 refuses a command tree that uses it.
            LegacyLog.warnOnce("argument-type:" + id, "Could not register the command argument type " + id + " for "
                    + argumentClass.getName() + " (" + refused + "). A 26.4 server stops when it builds a command "
                    + "that uses it.");
        }
    }

    // The same id on every side that has the mod, since it comes from the argument's class name.
    private static Identifier classId(Class<?> argumentClass) {
        String path = argumentClass.getName().toLowerCase(Locale.ROOT).replace('$', '/').replaceAll("[^a-z0-9/._-]", "_");
        return Identifier.fromNamespaceAndPath("retromod", "legacy_argument/" + path);
    }

    public static boolean isClassRecognized(Class<?> argumentClass) {
        return BY_CLASS.containsKey(argumentClass);
    }

    public static LegacyArgumentTypeInfo<?, ?> byClass(ArgumentType<?> argument) {
        LegacyArgumentTypeInfo<?, ?> info = BY_CLASS.get(argument.getClass());
        if (info == null) throw new IllegalArgumentException("Unrecognized argument type class " + argument.getClass());
        return info;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static LegacyArgumentTypeInfo.Template<?> unpack(ArgumentType<?> argument) {
        return ((LegacyArgumentTypeInfo) byClass(argument)).unpack(argument);
    }
}
