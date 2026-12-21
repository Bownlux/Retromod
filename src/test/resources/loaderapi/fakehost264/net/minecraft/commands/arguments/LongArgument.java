package net.minecraft.commands.arguments;

import com.mojang.brigadier.arguments.ArgumentType;

public class LongArgument {
    public static ArgumentType<Long> longArg() { return new HostArgument<>("longArg(any)"); }
    public static ArgumentType<Long> longArg(long min, long max) { return new HostArgument<>("longArg(" + min + ".." + max + ")"); }
}
