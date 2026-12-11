package net.minecraft.commands.arguments;

import com.mojang.brigadier.arguments.ArgumentType;

public class FloatArgument {
    public static ArgumentType<Float> floatArg() { return new HostArgument<>("floatArg(any)"); }
    public static ArgumentType<Float> floatArg(float min, float max) { return new HostArgument<>("floatArg(" + min + ".." + max + ")"); }
}
