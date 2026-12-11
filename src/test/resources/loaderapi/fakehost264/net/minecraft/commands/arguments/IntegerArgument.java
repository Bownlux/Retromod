package net.minecraft.commands.arguments;

import com.mojang.brigadier.arguments.ArgumentType;

public class IntegerArgument {
    public static ArgumentType<Integer> integer() { return new HostArgument<>("integer(any)"); }
    public static ArgumentType<Integer> integer(int min, int max) { return new HostArgument<>("integer(" + min + ".." + max + ")"); }
}
