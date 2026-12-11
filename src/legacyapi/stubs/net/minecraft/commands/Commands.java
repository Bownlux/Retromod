// Compile-only stub of a 26.3 and 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.commands;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;

public class Commands {
    public static <T> RequiredArgumentBuilder<CommandSourceStack, T> argument(String name, ArgumentType<T> type) { throw new UnsupportedOperationException(); }
}
