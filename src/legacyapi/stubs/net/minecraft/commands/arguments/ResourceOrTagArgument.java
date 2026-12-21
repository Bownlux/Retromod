// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.commands.arguments;

public class ResourceOrTagArgument {
    public interface Result<T> extends java.util.function.Predicate<net.minecraft.core.Holder<T>> {
        com.mojang.datafixers.util.Either<net.minecraft.core.Holder.Reference<T>, net.minecraft.core.HolderSet.Named<T>> unwrap();
        <E> java.util.Optional<Result<E>> cast(net.minecraft.resources.ResourceKey<? extends net.minecraft.core.Registry<E>> registry);
        String asPrintable();
    }
}
