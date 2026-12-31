/*
 * Retromod - Backwards Compatibility Layer for Minecraft Mods
 * Copyright (c) 2026 Bownlux. Licensed under MIT License.
 */
package com.retromod.legacyapi.minecraft.commands;

import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.arguments.StringRepresentableArgument;

/** The argument type 26.4 asks an old enum argument for, which a mod's subclass of StringRepresentableArgument never wrote. */
public final class LegacyEnumArgumentTypes {

    private LegacyEnumArgumentTypes() {}

    /** {@code argument.type()}: the argument as its own one value, the type 26.4's enum arguments have, and unregistered. */
    public static SerializableArgument.Type<?> type(StringRepresentableArgument<?> argument) {
        return SerializableArgument.singletonType(argument);
    }
}
