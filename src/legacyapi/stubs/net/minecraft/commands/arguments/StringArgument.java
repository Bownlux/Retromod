// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.commands.arguments;

import com.mojang.brigadier.arguments.ArgumentType;

public abstract class StringArgument {
    public static ArgumentType<String> word() { throw new UnsupportedOperationException(); }
    public static ArgumentType<String> string() { throw new UnsupportedOperationException(); }
    public static ArgumentType<String> greedyString() { throw new UnsupportedOperationException(); }
}
