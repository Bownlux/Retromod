// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.commands;

public interface ParseContext extends net.minecraft.server.permissions.PermissionSetSupplier {
    net.minecraft.core.HolderGetter.Provider holderGetters();
    net.minecraft.world.flag.FeatureFlagSet enabledFeatures();
    <T extends net.minecraft.world.level.storage.loot.Validatable> net.minecraft.commands.arguments.ValidationWrapper<T> getOrCreateValidationWrapper(
            net.minecraft.core.Holder<T> holder, net.minecraft.util.context.ContextKeySet keys) throws com.mojang.brigadier.exceptions.CommandSyntaxException;
    static ParseContext of(CommandSourceStack source) { throw new UnsupportedOperationException(); }
}
