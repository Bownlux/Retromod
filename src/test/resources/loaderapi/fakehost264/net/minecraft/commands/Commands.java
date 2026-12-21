package net.minecraft.commands;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.minecraft.commands.arguments.SerializableArgument;

public class Commands {
    public static LiteralArgumentBuilder<CommandSourceStack> literal(String name) {
        return LiteralArgumentBuilder.<CommandSourceStack>literal(name).forServerTree();
    }

    // Fabric API 0.169 refuses any argument that is not a serializable one, right here.
    public static <T> RequiredArgumentBuilder<CommandSourceStack, T> argument(String name, ArgumentType<T> type) {
        SerializableArgument.castOrThrow(type);
        return RequiredArgumentBuilder.<CommandSourceStack, T>argument(name, type).forServerTree();
    }
}
