// Compile-only stub of a Fabric API 26.1 to 26.4 host type for src/legacyapi; never packaged.
package net.fabricmc.fabric.api.client.model.loading.v1;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.server.packs.resources.PreparableReloadListener;

@FunctionalInterface
public interface PreparableModelLoadingPlugin<T> {
    static <T> void register(DataLoader<T> loader, PreparableModelLoadingPlugin<T> plugin) { throw new UnsupportedOperationException(); }

    void initialize(T data, ModelLoadingPlugin.Context pluginContext);

    @FunctionalInterface
    interface DataLoader<T> {
        CompletableFuture<T> load(PreparableReloadListener.SharedState state, Executor executor);
    }
}
