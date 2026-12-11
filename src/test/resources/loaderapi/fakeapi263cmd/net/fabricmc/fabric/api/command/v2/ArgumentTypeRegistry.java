package net.fabricmc.fabric.api.command.v2;

import com.mojang.brigadier.arguments.ArgumentType;
import net.minecraft.commands.synchronization.ArgumentTypeInfo;
import net.minecraft.resources.Identifier;

// Fabric API 0.164's shape; 0.169 for 26.4 removed the class.
public final class ArgumentTypeRegistry {
    public static <A extends ArgumentType<?>, T extends ArgumentTypeInfo.Template<A>> void registerArgumentType(
            Identifier id, Class<? extends A> argumentClass, ArgumentTypeInfo<A, T> info) {
        throw new UnsupportedOperationException();
    }
}
