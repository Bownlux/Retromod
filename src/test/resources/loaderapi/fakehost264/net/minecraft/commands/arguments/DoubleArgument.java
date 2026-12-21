package net.minecraft.commands.arguments;

import com.mojang.brigadier.arguments.ArgumentType;

public class DoubleArgument {
    public static ArgumentType<Double> doubleArg() { return new HostArgument<>("doubleArg(any)"); }
    public static ArgumentType<Double> doubleArg(double min, double max) { return new HostArgument<>("doubleArg(" + min + ".." + max + ")"); }
}
