package net.minecraft.commands.arguments;

import com.mojang.brigadier.arguments.ArgumentType;

public abstract class StringArgument {
    public static ArgumentType<String> word() { return new HostArgument<>("word"); }
    public static ArgumentType<String> string() { return new HostArgument<>("string"); }
    public static ArgumentType<String> greedyString() { return new HostArgument<>("greedyString"); }
}
