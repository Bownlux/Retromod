package net.minecraft.commands.arguments;

public class BooleanArgument {
    public static com.mojang.brigadier.arguments.ArgumentType<Boolean> bool() { return new HostArgument<>("bool"); }
}
