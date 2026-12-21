package net.minecraft.commands.synchronization;

import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.ArgumentType;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.network.FriendlyByteBuf;

public class SingletonArgumentInfo<A extends ArgumentType<?>> implements ArgumentTypeInfo<A, SingletonArgumentInfo<A>.Template> {
    public static <T extends ArgumentType<?>> SingletonArgumentInfo<T> contextFree(Supplier<T> constructor) { throw new UnsupportedOperationException(); }
    public static <T extends ArgumentType<?>> SingletonArgumentInfo<T> contextAware(Function<CommandBuildContext, T> constructor) { throw new UnsupportedOperationException(); }
    public void serializeToNetwork(Template template, FriendlyByteBuf buffer) {}
    public Template deserializeFromNetwork(FriendlyByteBuf buffer) { return null; }
    public void serializeToJson(Template template, JsonObject json) {}
    public Template unpack(A argument) { return null; }

    public final class Template implements ArgumentTypeInfo.Template<A> {
        public A instantiate(CommandBuildContext context) { return null; }
        public ArgumentTypeInfo<A, ?> type() { return null; }
    }
}
