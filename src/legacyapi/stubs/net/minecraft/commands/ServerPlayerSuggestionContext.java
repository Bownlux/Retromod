// Compile-only stub of a 26.4 host type for src/legacyapi; never packaged.
package net.minecraft.commands;

public class ServerPlayerSuggestionContext implements net.minecraft.commands.suggestions.SuggestionContext {
    public net.minecraft.world.entity.Entity entity() { throw new UnsupportedOperationException(); }
    public net.minecraft.server.permissions.PermissionSet permissions() { throw new UnsupportedOperationException(); }
    public net.minecraft.core.HolderLookup.Provider holderLookups() { throw new UnsupportedOperationException(); }
    public net.minecraft.world.level.Level level() { throw new UnsupportedOperationException(); }
    public net.minecraft.server.MinecraftServer server() { throw new UnsupportedOperationException(); }
    public net.minecraft.core.HolderGetter.Provider holderGetters() { throw new UnsupportedOperationException(); }
    public net.minecraft.world.flag.FeatureFlagSet enabledFeatures() { throw new UnsupportedOperationException(); }
    public <T extends net.minecraft.world.level.storage.loot.Validatable> net.minecraft.commands.arguments.ValidationWrapper<T> getOrCreateValidationWrapper(
            net.minecraft.core.Holder<T> holder, net.minecraft.util.context.ContextKeySet keys) { throw new UnsupportedOperationException(); }
}
